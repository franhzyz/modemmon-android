package ru.franh.modemmon.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Данные модема из движка MedveModem (ubus-объект medvemodem) — без CGI и без shell,
 * поэтому работают и под отдельным входом приложения (medvemodem-app, группы движка).
 *
 * Один опрос: `device` (из памяти движка, модем не трогает) + `cells` с уровнями
 * (движок читает не чаще раза в 30 с, там же температура heat) + `signal_history`.
 * Ответ движка приводится к схеме 2 телеметрии и разбирается общим ModemSnapshot.parse.
 */
object EngineSource {

    /** Фоновые задания движка (тест скорости для входа приложения — только через него). */
    const val BG = "/usr/libexec/medvemodem/bg"

    /** [denied] — вызов отклонён (сессия умерла либо у входа нет прав): решает вызывающий. */
    class Result(val snap: ModemSnapshot, val denied: Boolean = false)

    /** Методы, в которых этому входу отказано: не переспрашиваем до следующего входа. */
    private val denied = ConcurrentHashMap.newKeySet<String>()

    /** Последний снимок счётчиков трафика (байты → момент) для скорости по разности. */
    private val lastTraffic = ConcurrentHashMap<String, Pair<Pair<Long, Long>, Long>>()

    /** Последнее тепло (cells → heat) по модему: подставляется, когда соты в этом опросе не читались. */
    private val lastHeat = ConcurrentHashMap<String, JSONObject>()

    fun reset() {
        denied.clear()
    }

    fun isDenied(method: String): Boolean = "medvemodem.$method" in denied

    /** Вызов движка с памятью отказов; null — метод этому входу недоступен. */
    fun call(
        baseUrl: String,
        token: String,
        method: String,
        args: JSONObject?,
        timeoutMs: Int = 8000
    ): Ubus.Reply? {
        val key = "medvemodem.$method"
        if (key in denied) return null
        val r = Ubus.call(baseUrl, token, "medvemodem", method, args, timeoutMs)
        if (r.denied && r.code == 6) denied.add(key)
        return r
    }

    fun snapshot(
        baseUrl: String,
        token: String,
        id: String,
        withCells: Boolean,
        withHistory: Boolean
    ): Result {
        val dev = Ubus.call(baseUrl, token, "medvemodem", "device", JSONObject().put("id", id))
        if (!dev.ok) return Result(ModemSnapshot.offline(dev.error), denied = dev.denied)
        val rec = dev.data ?: return Result(ModemSnapshot.offline("Пустой ответ движка"))

        var cells: JSONArray? = null
        var heat: JSONObject? = null
        if (withCells) {
            call(baseUrl, token, "cells", JSONObject().put("id", id).put("levels", true))
                ?.takeIf { it.ok }?.data?.let { d ->
                    cells = d.optJSONArray("cells")
                    heat = d.optJSONObject("heat")
                    heat?.let { lastHeat[id] = it }
                }
        } else {
            heat = lastHeat[id]
        }
        val hist = if (withHistory) {
            call(
                baseUrl, token, "signal_history",
                JSONObject().put("id", id).put("range", "5m")
            )?.takeIf { it.ok }?.data
        } else null
        // Модем, которого ModemManager не держит (RNDIS, движок сам читает AT): сигнал — из
        // последнего замера движка (kept: модем не опрашивается)
        val mmNow = rec.optJSONObject("modemmanager") ?: JSONObject()
        val metrics = if (mmNow.optJSONObject("signal") == null || !mmNow.has("signal_quality_percent")) {
            call(baseUrl, token, "metrics", JSONObject().put("id", id).put("kept", true))
                ?.takeIf { it.ok }?.data?.optJSONObject("metrics")
        } else null
        val json = toSchema2(rec, cells, heat, hist, metrics)
        return Result(ModemSnapshot.parse(json.toString()))
    }

    const val NO_MODEM_ACCESS =
        "Этот вход не даёт доступа к данным модема. Создайте вход для приложения в LuCI: " +
            "MedveModem → Настройки → Уведомления → «Приложение на телефоне»"

    /** Ответ движка → JSON схемы 2 (те же поля, что отдавала телеметрия). */
    fun toSchema2(
        d: JSONObject,
        cells: JSONArray?,
        heat: JSONObject?,
        hist: JSONObject?,
        metrics: JSONObject?
    ): JSONObject {
        val mm = d.optJSONObject("modemmanager") ?: JSONObject()
        val sess = d.optJSONObject("session") ?: JSONObject()
        val net = sess.optJSONObject("netifd") ?: JSONObject()
        val up = d.optJSONObject("uplink") ?: JSONObject()
        val diag = d.optJSONObject("diagnosis") ?: JSONObject()
        val conn = d.optJSONObject("connection") ?: JSONObject()
        val sim = mm.optJSONObject("sim_card") ?: JSONObject()
        val bearer = mm.optJSONObject("bearer") ?: JSONObject()
        val ipv4 = bearer.optJSONObject("ipv4") ?: JSONObject()
        val traffic = up.optJSONObject("traffic") ?: JSONObject()
        val quota = d.optJSONObject("quota") ?: JSONObject()
        val tech = mm.arr("access_technology").ifEmpty { metrics?.arr("access_technology").orEmpty() }

        // Соты: чтение движка по AT (с уровнями), иначе то, что держит ModemManager
        val list = cells ?: mm.optJSONObject("ca")?.optJSONArray("cells")
        val lteCells = mutableListOf<JSONObject>()
        val nrCells = mutableListOf<JSONObject>()
        val neighbours = mutableListOf<JSONObject>()
        for (i in 0 until (list?.length() ?: 0)) {
            val c = list?.optJSONObject(i) ?: continue
            val role = c.str("role")
            val serving = if (c.has("serving")) c.optBoolean("serving", false) else role != "neighbour"
            if (!serving || role == "neighbour") {
                neighbours += c
            } else if (cellType(c) == "5gnr") {
                nrCells += c
            } else {
                lteCells += c
            }
        }
        val primaryLte = lteCells.firstOrNull { it.str("role") == "primary" } ?: lteCells.firstOrNull()
        val primaryNr = nrCells.firstOrNull { it.str("role").let { r -> r == "primary" || r == "scg-primary" } }
            ?: nrCells.firstOrNull()
        val secondaries = (lteCells.filter { it !== primaryLte } + nrCells.filter { it !== primaryNr })
        val caOn = secondaries.any { it.str("state") != "deactivated" }

        val sigLte = mm.optJSONObject("signal")?.optJSONObject("lte")
            ?: metrics?.optJSONObject("signal")?.optJSONObject("lte")
        val sigNr = mm.optJSONObject("signal")?.optJSONObject("5g")
        val lte = link(sigLte, primaryLte)
        val nr = link(sigNr, primaryNr)
        val plmn = mm.str("operator_code").ifBlank { sim.str("operator_code") }
        val now = System.currentTimeMillis() / 1000
        val since = sess.long("since")

        val root = JSONObject()
            .put("schema_version", 2)
            .put("ts", now)
            .put("online", true)
            .put("rat", ratOf(tech, if (caOn) secondaries.size else 0))
            .put("operator", mm.str("operator").ifBlank { metrics?.str("operator").orEmpty() })
            .put("plmn", plmn)
            .put("ca_active", caOn)
            .put("lte", lte)
            .put("nr", nr)
            .put("ca", JSONObject().put("active", caOn)
                .put("primary", primaryLte?.let { carrier(it) } ?: primaryNr?.let { carrier(it) } ?: JSONObject())
                .put("secondaries", JSONArray().also { a -> secondaries.forEach { a.put(carrier(it)) } }))
            .put("neighbors", JSONArray().also { a -> neighbours.forEach { a.put(neighbor(it)) } })
            .put("traffic", trafficOf(d.str("device_id").ifBlank { "modem" }, traffic, since ?: 0L, now))
            .put("device", JSONObject()
                .put("manufacturer", mm.str("manufacturer").ifBlank { d.str("manufacturer") })
                .put("model", mm.str("model").ifBlank { d.str("model") })
                .put("firmware", mm.str("firmware"))
                .put("state", mm.str("state"))
                .put("power_state", mm.str("power_state"))
                .put("signal_quality_percent", mm.opt("signal_quality_percent") ?: metrics?.opt("signal_quality_percent"))
                .put("imei_masked", mask(mm.str("imei")))
                .put("uptime", net.long("uptime") ?: sess.long("since")?.takeIf { it > 0 }?.let { now - it }))
            .put("sim", JSONObject()
                .put("card_status", cardStatus(mm))
                .put("operator_code", plmn)
                .put("operator_name", mm.str("operator"))
                .put("iccid_masked", mask(sim.str("iccid")))
                .put("imsi_masked", mask(sim.str("imsi"))))
            .put("bearer", JSONObject()
                .put("connected", sess.str("state") == "connected")
                .put("apn", conn.str("apn").ifBlank {
                    d.optJSONArray("netif")?.optJSONObject(0)?.str("apn").orEmpty()
                })
                .put("interface", net.str("l3_device").ifBlank { up.str("device") })
                .put("ip_type", if (net.optBoolean("ipv6")) "ipv4/ipv6" else "ipv4")
                .put("ipv4_address", ipv4.str("address"))
                .put("ipv4_prefix", ipv4.opt("prefix"))
                .put("ipv4_mtu", ipv4.opt("mtu") ?: up.optJSONObject("network")?.opt("mtu")))
            .put("network_info", JSONObject()
                .put("registration", mm.str("registration"))
                .put("roaming", mm.str("registration") == "roaming")
                .put("mcc", plmn.take(3))
                .put("mnc", plmn.drop(3))
                .put("packet_service", if (sess.str("state") == "connected") "есть" else sess.str("state")))
            .put("engine", JSONObject()
                .put("source", "medvemodem")
                .put("device_id", d.str("device_id"))
                .put("diagnosis_ok", diag.opt("ok"))
                .put("diagnosis_reason", diag.str("reason"))
                .put("diagnosis_detail", diag.str("detail"))
                .put("reach_latency_ms", up.optJSONObject("reach")?.opt("latency_ms"))
                .put("quota_used_bytes", quota.opt("used_bytes")))

        heat?.let { h ->
            root.optJSONObject("device")?.put("temp_c", h.opt("modem_c"))?.put("temp_pa_c", h.opt("pa_c"))
        }
        hist?.let { root.put("signal_history", it) }
        root.put("antennas", antennas(mm))
        return root
    }

    /** Антенные цепи: NR, когда он есть, иначе LTE. */
    private fun antennas(mm: JSONObject): JSONArray {
        val ant = mm.optJSONObject("antennas") ?: return JSONArray()
        val chains = (ant.optJSONObject("nr") ?: ant.optJSONObject("lte"))?.optJSONArray("chains")
            ?: ant.optJSONObject("lte")?.optJSONArray("chains")
            ?: return JSONArray()
        return JSONArray().also { a ->
            for (i in 0 until chains.length()) {
                val c = chains.optJSONObject(i) ?: continue
                a.put(JSONObject()
                    .put("chain", c.opt("chain"))
                    .put("rsrp", c.opt("rsrp"))
                    .put("power", c.opt("power"))
                    .put("phase", c.opt("phase"))
                    .put("tuned", c.opt("tuned"))
                    .put("ecio", c.opt("ecio")))
            }
        }
    }

    private fun link(signal: JSONObject?, cell: JSONObject?): JSONObject {
        val o = JSONObject()
        if (signal != null) {
            o.put("present", true)
                .put("rsrp", signal.opt("rsrp"))
                .put("rsrq", signal.opt("rsrq"))
                .put("sinr", signal.opt("snr"))
                .put("rssi", signal.opt("rssi"))
        }
        if (cell != null) {
            o.put("present", true)
                .put("band", bandOf(cell))
                .put("arfcn", cellArfcn(cell))
                .put("pci", intOf(cell, "pci"))
                .put("tac", cell.str("tac"))
                .put("bw_dl_mhz", cellBw(cell)?.toInt())
                .put("cell_id", cellId(cell))
        }
        return o
    }

    private fun carrier(c: JSONObject): JSONObject = JSONObject()
        .put("band", bandOf(c))
        .put("arfcn", cellArfcn(c))
        .put("pci", intOf(c, "pci"))
        .put("bw_dl_mhz", cellBw(c)?.toInt())

    private fun neighbor(c: JSONObject): JSONObject = JSONObject()
        .put("rat", if (cellType(c) == "5gnr") "NR" else "LTE")
        .put("relation", "neighbor")
        .put("band", bandOf(c))
        .put("arfcn", cellArfcn(c))
        .put("pci", intOf(c, "pci"))
        .put("rsrp", c.opt("rsrp"))
        .put("rsrq", c.opt("rsrq"))
        .put("rssi", c.opt("rssi"))

    /** Скорость — по разности счётчиков между опросами (бит/с), как в телеметрии. */
    private fun trafficOf(key: String, traffic: JSONObject, since: Long, now: Long): JSONObject {
        val rx = traffic.long("rx_bytes")
        val tx = traffic.long("tx_bytes")
        var dl: Long? = null
        var ul: Long? = null
        if (rx != null && tx != null) {
            val t = System.currentTimeMillis()
            lastTraffic[key]?.let { (prev, at) ->
                val dt = (t - at) / 1000.0
                val dRx = rx - prev.first
                val dTx = tx - prev.second
                if (dt in 0.5..30.0 && dRx >= 0 && dTx >= 0) {
                    dl = (dRx * 8 / dt).toLong()
                    ul = (dTx * 8 / dt).toLong()
                }
            }
            lastTraffic[key] = (rx to tx) to t
        }
        return JSONObject()
            .put("dl_rate", dl)
            .put("ul_rate", ul)
            .put("total_dl", rx)
            .put("total_ul", tx)
            .put("connect_time", since?.takeIf { it > 0 && now > it }?.let { now - it })
    }

    private fun ratOf(tech: List<String>, secondaries: Int): String {
        val t = tech.map { it.lowercase() }
        val nr = t.any { it == "5gnr" || it == "nr5g" || it == "5g" }
        val lte = t.any { it == "lte" }
        return when {
            nr && lte -> "5G NSA"
            nr -> "5G SA"
            lte -> if (secondaries > 0) "LTE+ CA" else "LTE"
            t.any { it == "umts" || it == "3g" } -> "3G"
            t.any { it == "gsm" || it == "2g" } -> "2G"
            else -> tech.joinToString(", ")
        }
    }

    private fun cardStatus(mm: JSONObject): String {
        if (mm.isNull("sim") && !mm.has("sim")) return ""
        val lock = mm.str("unlock_required").lowercase()
        return when {
            !mm.has("sim") -> ""
            mm.isNull("sim") -> "нет SIM"
            lock == "sim-pin" || lock == "sim-puk" -> lock.removePrefix("sim-").uppercase()
            else -> "READY"
        }
    }

    private fun mask(v: String): String =
        if (v.isBlank()) "" else "****" + v.takeLast(4)

    private fun cellType(c: JSONObject): String =
        c.str("type").ifBlank { if (c.has("nrarfcn")) "5gnr" else "lte" }

    private fun bandOf(c: JSONObject): String {
        val nr = cellType(c) == "5gnr"
        val b = c.opt("band")
        val n = when (b) {
            is Number -> b.toInt()
            is String -> b.trim().removePrefix("eutran-").removePrefix("ngran-").toIntOrNull()
            else -> null
        }
        return when {
            n != null -> if (nr) "n$n" else "$n"
            b is String && b.isNotBlank() -> b.trim()
            else -> ""
        }
    }

    private fun cellArfcn(c: JSONObject): Int? =
        (c.opt("earfcn") ?: c.opt("nrarfcn")).let { v ->
            when (v) {
                is Number -> v.toInt()
                is String -> v.toIntOrNull()
                else -> null
            }
        }

    private fun cellBw(c: JSONObject): Double? =
        (c.opt("bandwidth_mhz") ?: c.opt("bandwidth")).let { v ->
            when (v) {
                is Number -> v.toDouble()
                is String -> v.toDoubleOrNull()
                else -> null
            }
        }

    private fun intOf(c: JSONObject, key: String): Int? = when (val v = c.opt(key)) {
        is Number -> v.toInt()
        is String -> v.toIntOrNull() ?: v.toLongOrNull(16)?.toInt()
        else -> null
    }

    private fun cellId(c: JSONObject): Long? = when (val v = c.opt("ci") ?: c.opt("cell_id")) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: v.toLongOrNull(16)
        else -> null
    }

    private fun JSONObject.str(key: String): String =
        if (!has(key) || isNull(key)) "" else optString(key, "").trim()

    private fun JSONObject.long(key: String): Long? = when (val v = opt(key)) {
        is Number -> v.toLong()
        is String -> v.trim().toLongOrNull()
        else -> null
    }

    private fun JSONObject.arr(key: String): List<String> {
        val a = optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).map { a.optString(it) }
    }
}
