package ru.franh.modemmon.debug

import android.app.Activity
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import ru.franh.modemmon.data.EngineSource
import ru.franh.modemmon.data.Network
import ru.franh.modemmon.data.RouterNet
import ru.franh.modemmon.data.SystemInfo
import ru.franh.modemmon.data.Ubus
import ru.franh.modemmon.data.Uplink
import ru.franh.modemmon.data.Vault
import ru.franh.modemmon.data.Vpn
import ru.franh.modemmon.data.Wifi
import ru.franh.modemmon.data.Routes
import ru.franh.modemmon.data.UciConfig
import ru.franh.modemmon.vm.MMTERM
import ru.franh.modemmon.vm.MMTERM_DIR
import java.io.File
import java.net.URL

/**
 * Самопроверка отладочной сборки (только src/debug; в release этого класса нет).
 * Запуск с ПК:
 *   adb shell am start -n ru.franh.modemmon.debug/ru.franh.modemmon.MainActivity \
 *     --es selftest 1 --es cmd login --es url http://192.168.2.1 --es user … --es pass … --es id <device_id>
 * Отчёт: adb shell run-as ru.franh.modemmon.debug cat cache/selftest.json
 */
object SelfTest {

    fun run(context: Context, intent: Intent) {
        Thread {
            val out = JSONObject()
            try {
                when (intent.getStringExtra("cmd")) {
                    "login" -> loginFlow(intent, out)
                    "admin" -> adminFlow(intent, out)
                    // adb exec-in run-as ru.franh.modemmon.debug sh -c 'cat > cache/acls.json' < acls.json
                    "acls" -> {
                        val a = JSONObject(File(context.cacheDir, "acls.json").readText())
                        out.put("access_root", ru.franh.modemmon.vm.accessOf("root", a).toString())
                        out.put("access_named", ru.franh.modemmon.vm.accessOf("someadmin", a).toString())
                        out.put("acls_grants_all", Ubus.grantsAll(a))
                    }
                    else -> out.put("error", "unknown cmd")
                }
                checks(out)
            } catch (e: Throwable) {
                out.put("crash", e.toString())
            }
            out.put("ts", System.currentTimeMillis())
            File(context.cacheDir, "selftest.json").writeText(out.toString(2))
            (context as? Activity)?.runOnUiThread { context.finish() }
        }.start()
    }

    private fun loginFlow(intent: Intent, out: JSONObject) {
        val url = intent.getStringExtra("url") ?: "http://192.168.2.1"
        val user = intent.getStringExtra("user") ?: run { out.put("error", "no user"); return }
        val pass = intent.getStringExtra("pass") ?: run { out.put("error", "no pass"); return }
        val id = intent.getStringExtra("id")
        val login = Ubus.login(url, user, pass)
        out.put("login_ok", login.ok).put("login_error", login.error).put("login_code", login.code)
        val acls = login.data?.optJSONObject("acls")
        out.put("acls_groups", acls?.optJSONObject("access-group")?.keys()?.asSequence()?.toList())
        out.put("grants_all", Ubus.grantsAll(acls))
        val token = login.data?.optString("token")
        if (token.isNullOrBlank() || id == null) return
        val r1 = EngineSource.snapshot(url, token, id, withCells = true, withHistory = false)
        out.put("snap1", describe(r1.snap)).put("snap1_denied", r1.denied)
        Thread.sleep(2500)
        val r2 = EngineSource.snapshot(url, token, id, withCells = false, withHistory = true)
        out.put("snap2", describe(r2.snap))
        val probe = Ubus.call(
            url, token, "file", "exec",
            JSONObject().put("command", "/bin/sh").put("params", JSONArray().put("-c").put("id"))
        )
        out.put("shell_probe_ok", probe.ok).put("shell_probe_error", probe.error).put("shell_probe_denied", probe.denied)
        val bg = Ubus.call(
            url, token, "file", "exec",
            JSONObject().put("command", EngineSource.BG).put("params", JSONArray().put("get").put("app-speed-selftest"))
        )
        out.put("bg_get", bg.data?.optString("stdout")?.trim() ?: bg.error)
        val up = Ubus.call(url, token, "medvemodem", "uplink", JSONObject())
        out.put("uplink_ok", up.ok).put("uplink_paths", up.data?.optJSONArray("paths")?.length())
        Ubus.call(url, token, "session", "destroy", JSONObject().put("ubus_rpc_session", token))
    }

    /**
     * Разделы администратора: каждый источник данных вызывается тем же кодом, что и на экране,
     * под входом root. Отчёт по экрану: ok(N) либо текст ошибки. Ничего не перезапускает:
     * из действий — только создание и удаление пробного архива /tmp/mm-selftest.tar.gz.
     */
    private fun adminFlow(intent: Intent, out: JSONObject) {
        val url = intent.getStringExtra("url") ?: "http://192.168.2.1"
        val user = intent.getStringExtra("user") ?: "root"
        val pass = intent.getStringExtra("pass") ?: run { out.put("error", "no pass"); return }
        val login = Ubus.login(url, user, pass)
        if (!login.ok) { out.put("login_error", login.error); return }
        val token = login.data?.optString("token") ?: run { out.put("login_error", "no token"); return }
        out.put("access", ru.franh.modemmon.vm.accessOf(user, login.data?.optJSONObject("acls")).toString())
        val r = JSONObject()
        out.put("screens", r)
        fun put(name: String, err: String?, ok: String) {
            r.put(name, if (err != null) "ERR($err)" else ok)
        }
        fun run(name: String, o: String?, e: String?) =
            if (o == null) r.put(name, "ERR(${e ?: "no output"})")
            else r.put(name, "ok(${o.trim().lines().size} lines)")
        fun cmd(name: String, command: String, params: List<String>) {
            val (o, e) = SystemInfo.exec(url, token, command, params, 20_000)
            run(name, o, e)
        }
        try {
            SystemInfo.packages(url, token).let { (d, e) -> put("packages", e, "ok(${d.size})") }
            SystemInfo.services(url, token).let { (d, e) -> put("services", e, "ok(${d.size})") }
            SystemInfo.leds(url, token).let { (d, e) -> put("leds", e, "ok(${d.size})") }
            SystemInfo.processes(url, token).let { (d, e) -> put("processes", e, "ok(${d.size})") }
            Network.log(url, token).let { (d, e) -> put("log", e, "ok(${d.size})") }
            SystemInfo.readFile(url, token, "/etc/crontabs/root").let { (t, e) ->
                put("crontab", e, "ok(${t?.lines()?.size ?: 0} lines)")
            }
            SystemInfo.thermals(url, token).let { (d, e) -> put("thermals", e, "ok($d)") }
            SystemInfo.cpuFreq(url, token).let { (d, e) -> put("cpu_freq", e, "ok(${d?.coresMhz?.size ?: 0} cores)") }
            SystemInfo.board(url, token).let { (d, e) ->
                put("board", e, "ok(${d?.optJSONObject("model")?.optString("name")})")
            }
            for (p in listOf("/proc/uptime", "/proc/meminfo", "/proc/loadavg", "/proc/sys/kernel/osrelease",
                    "/proc/sys/kernel/hostname", "/etc/openwrt_release", "/etc/openwrt_version")) {
                SystemInfo.readFile(url, token, p).let { (t, e) -> put("read$p", e, "ok(${t?.trim()?.take(24)})") }
            }
            Routes.list(url, token).let { (d, e) -> put("routes", e, "ok(${d.size})") }
            cmd("firewall_print", "/sbin/fw4", listOf("print"))
            cmd("clients", "/bin/sh", listOf("-c", ru.franh.modemmon.ui.CLIENTS_SCRIPT))
            cmd("wol_check", "/bin/sh", listOf("-c", "command -v /usr/bin/etherwake >/dev/null && echo yes || echo no"))
            Network.interfaces(url, token).let { (d, e) -> put("ifaces", e, "ok(${d.size})") }
            Network.leases(url, token).let { (d, e) -> put("leases", e, "ok(${d.size})") }
            Network.ping(url, token, "192.168.2.137", null, 2).let { (o, e) -> run("ping", o, e) }
            Wifi.devices(url, token).let { (devs, e) ->
                put("wifi_devices", e, "ok(${devs.size})")
                devs.forEach { d ->
                    Wifi.info(url, token, d).let { (i, ie) -> put("wifi_info_$d", ie, "ok(${i?.ssid})") }
                    Wifi.assoc(url, token, d).let { put("wifi_assoc_$d", null, "ok(${it.size})") }
                }
            }
            Uplink.status(url, token).let { (st, e) ->
                put("uplink", e, "ok(${st?.paths?.size ?: 0} paths)")
                st?.paths.orEmpty().forEach { p ->
                    val (code, pe) = Uplink.probe(url, token, p.device)
                    r.put("probe_${p.device}", pe ?: code)
                }
            }
            val u = JSONObject()
            for (c in listOf("network", "system", "dhcp", "firewall", "wireless", "medvemodem", "dropbear")) {
                val (secs, e) = UciConfig.get(url, token, c)
                u.put(c, if (e != null) "ERR($e)" else "ok(${secs.size})")
            }
            r.put("uci", u)
            Vpn.instances(url, token, "wg").let { (d, e) -> put("vpn_wg", e, "ok(${d.size})") }
            Vpn.instances(url, token, "awg").let { (d, e) -> put("vpn_awg", e, "ok(${d.size})") }
            SystemInfo.serviceStatus(url, token, "cron").let { (s, e) ->
                put("service_status_cron", e, "ok(running=${s?.running} enabled=${s?.enabled})")
            }
            SystemInfo.createBackup(url, token, "mm-selftest.tar.gz").let { put("backup_create", it, "ok") }
            SystemInfo.backups(url, token).let { (d, e) ->
                put("backups", e, "ok(${d.filter { it.first == "mm-selftest.tar.gz" }.size} selftest, ${d.size} total)")
            }
            SystemInfo.exec(url, token, "/bin/sh", listOf("-c", "rm -f /tmp/mm-selftest.tar.gz"), 8_000)

            // терминал: mmterm v2 из пакета (команда файлом), затем упрощённый режим — оба как в runTerm
            val b64 = android.util.Base64.encodeToString(
                "echo term-ok; echo \"a b 'c' \$HOME\"\necho __DONE=\$?\n".toByteArray(Charsets.UTF_8),
                android.util.Base64.NO_WRAP
            )
            val mm = SystemInfo.execFull(url, token, MMTERM, listOf("check"), 6_000)
            r.put("mmterm", mm.error ?: mm.stdout?.trim() ?: "")
            if (mm.stdout?.contains("ok v2") == true) {
                val mw = SystemInfo.writeFileB64(url, token, MMTERM_DIR + "/cmd.in", b64)
                val ms = if (mw != null) SystemInfo.ExecResult(null, null, null, mw) else SystemInfo.execFull(
                    url, token, MMTERM, listOf("start", MMTERM_DIR + "/cmd.in"), 15_000
                )
                Thread.sleep(1800)
                val mp = SystemInfo.execFull(url, token, MMTERM, listOf("poll"), 8_000)
                SystemInfo.execFull(url, token, MMTERM, listOf("stop"), 10_000)
                val mpid = ms.stdout?.lineSequence()?.firstOrNull { it.startsWith("started ") }
                    ?.removePrefix("started ")?.trim()?.toIntOrNull() ?: 0
                put("term_mmterm", ms.error ?: mp.error, "pid=$mpid out=${mp.stdout?.trim()?.replace("\n", " | ")}")
            }
            val werr = SystemInfo.writeFileB64(url, token, "/tmp/.mm_cmd", b64)
            val start = if (werr != null) SystemInfo.ExecResult(null, null, null, werr) else SystemInfo.execFull(
                url, token, "/bin/sh",
                listOf("-c", ru.franh.modemmon.vm.termFallbackRunner()), 15_000
            )
            Thread.sleep(1800)
            val (termOut, termErr) = SystemInfo.readFile(url, token, "/tmp/.mm_term_out")
            SystemInfo.execFull(
                url, token, "/bin/sh",
                listOf("-c", "rm -f /tmp/.mm_term_out /tmp/.mm_cmd /tmp/.mm_pid; true"), 8_000
            )
            val pid = start.stdout?.lineSequence()?.firstOrNull { it.startsWith("__PID=") }
                ?.removePrefix("__PID=")?.trim()?.toIntOrNull() ?: 0
            put("term_fallback", start.error ?: termErr, "pid=$pid out=${termOut?.trim()?.replace("\n", " | ")}")
        } finally {
            Ubus.call(url, token, "session", "destroy", JSONObject().put("ubus_rpc_session", token))
        }
    }

    private fun checks(out: JSONObject) {
        val lan = JSONObject()
        for ((u, expect) in listOf(
            "http://192.168.2.1/ubus" to true,
            "http://10.0.0.1/" to true,
            "http://172.16.5.5/" to true,
            "http://100.64.7.9/" to true,
            "http://router.lan/" to true,
            "http://openwrt/" to true,
            "http://8.8.8.8/" to false,
            "http://example.com/" to false,
            "https://example.com/" to true,
            "http://192.168.2.147:8080/" to true,
            "http://[fe80::1]/" to true
        )) {
            val got = runCatching { RouterNet.isLan(URL(u)) }.getOrDefault(false)
            lan.put(u, if (got == expect) "ok($got)" else "FAIL($got, expected $expect)")
        }
        out.put("lan_checks", lan)
        val plain = "p@ss-тест-123"
        val enc = Vault.encrypt(plain)
        out.put("vault_roundtrip", enc != null && Vault.decrypt(enc) == plain)
        out.put("cipher_len", enc?.length)
    }

    private fun describe(s: ru.franh.modemmon.data.ModemSnapshot): JSONObject = JSONObject()
        .put("online", s.online).put("error", s.error)
        .put("rat", s.rat).put("operator", s.operator).put("plmn", s.plmn).put("ca_active", s.caActive)
        .put("lte", s.lte.toString()).put("nr", s.nr.toString())
        .put("ca_primary", s.caPrimary?.toString()).put("ca_secondary_n", s.caSecondaries.size)
        .put("neighbors_n", s.neighbors.size)
        .put("traffic", s.traffic.toString())
        .put("device", s.device.toString())
        .put("sim_iccid", s.sim.iccidMasked).put("sim_imsi", s.sim.imsiMasked).put("sim_card", s.sim.cardStatus)
        .put("bearer", s.bearer.toString())
        .put("network", s.networkInfo.toString())
        .put("antennas_n", s.antennas.size).put("history_n", s.signalHistory.size)
        .put("engine", s.engine.toString())
}
