package ru.franh.modemmon.data

import org.json.JSONObject

/**
 * Разбор ответа теста скорости движка (/usr/libexec/medvemodem/bg speedtest).
 *
 * Замер идёт на роутере в фоне и разрешён даже входу приложения. Пока он идёт,
 * bg отвечает «running»; по завершении первой строкой «done <код> <байт stderr>»,
 * за ней одна строка JSON:
 * {"device":"wwan0","server":"…","down":{"kbps":[…],"bytes":N,"error"?},"up":{…},"error"?}
 */
object EngineSpeedTest {

    /** Итог замера: скорости в Мбит/с. */
    class Outcome(
        val downAvg: Double? = null,
        val downPeak: Double? = null,
        val upAvg: Double? = null,
        val upPeak: Double? = null,
        val server: String? = null,
        val downBytes: Long? = null,
        val upBytes: Long? = null,
        val error: String? = null
    )

    /** null — тест ещё идёт либо ответа нет. */
    fun parse(out: String): Outcome? {
        val line = out.lineSequence().firstOrNull { it.trim().startsWith("{") } ?: return null
        val o = try {
            JSONObject(line.trim())
        } catch (e: Exception) {
            return Outcome(null, null, null, null, null, null, null, "Ответ движка не разобрать")
        }
        val down = o.optJSONObject("down")
        val up = o.optJSONObject("up")
        val d = speed(down)
        val u = speed(up)
        val errors = mutableListOf<String>()
        o.optString("error").takeIf { it.isNotBlank() }?.let { errors += it }
        return Outcome(
            downAvg = d.first,
            downPeak = d.second,
            upAvg = u.first,
            upPeak = u.second,
            server = o.optString("server").ifBlank { null },
            downBytes = down?.optLong("bytes")?.takeIf { it > 0 },
            upBytes = up?.optLong("bytes")?.takeIf { it > 0 },
            error = errors.joinToString("; ").ifBlank { null }
        )
    }

    /** (средняя, пиковая) скорость по посекундным замерам, Мбит/с. */
    private fun speed(dir: JSONObject?): Pair<Double?, Double?> {
        val arr = dir?.optJSONArray("kbps") ?: return null to null
        val v = (0 until arr.length()).mapNotNull { i ->
            val x = arr.optDouble(i)
            if (x.isNaN() || x < 0) null else x
        }
        if (v.isEmpty()) return null to null
        return (v.average() / 1000.0) to (v.max() / 1000.0)
    }
}
