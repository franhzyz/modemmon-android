package ru.franh.modemmon.data

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Клиент ubus JSON-RPC (OpenWrt rpcd, endpoint /ubus).
 *
 * Зачем: телеметрия читается своим лёгким эндпоинтом, а для управления
 * (uci, AT, SMS, USSD, сеть) нужен ubus. Прямой вызов лучше, чем
 * /cgi-bin/luci/admin/ubus: не требует установленного LuCI и его куки.
 *
 * Формат запроса:
 *   {"jsonrpc":"2.0","id":1,"method":"call","params":["<token>","<obj>","<method>",{...}]}
 * Формат ответа:
 *   {"jsonrpc":"2.0","id":1,"result":[<код>,<данные>]}
 * Код 0 — успех, иначе — ошибка ubus (см. [statusText]).
 */
object Ubus {

    /**
     * Результат вызова: либо данные, либо текст ошибки.
     * [code] — код ubus (0 — успех, 3 — метода нет, 4 — не найдено, 6 — нет прав, 7 — таймаут).
     * [denied] — входу не разрешён этот метод либо сессия больше не действует:
     * rpcd отвечает одинаково («Access denied»), поэтому после одного перелогина
     * повтор не делают, а функцию скрывают.
     */
    data class Reply(
        val data: JSONObject?,
        val error: String?,
        val code: Int = 0,
        val denied: Boolean = false
    ) {
        val ok: Boolean get() = error == null
    }

    private const val TOKEN_NONE = "00000000000000000000000000000000"

    /** Вход приложения, который делает карточка LuCI «Приложение на телефоне». */
    const val APP_USER = "medvemodem-app"

    /** Группы прав движка: модем без shell и (по галочке) AT-команды. */
    const val GROUP_APP = "medvemodem-app"
    const val GROUP_AT = "medvemodem-app-at"

    /**
     * Логин в rpcd. Возвращает токен сессии и права входа (acls) или ошибку.
     * Код 6 на login — неверный пароль или вход отключён на роутере.
     */
    fun login(
        baseUrl: String,
        user: String,
        password: String,
        timeoutMs: Int = 6000
    ): Reply {
        val args = JSONObject().put("username", user).put("password", password)
        val reply = post(baseUrl, TOKEN_NONE, "session", "login", args, timeoutMs)
        val token = reply.data?.optString("ubus_rpc_session").orEmpty()
        if (!reply.ok) {
            return if (reply.code == 6) {
                Reply(null, "Неверный логин или пароль, либо вход отключён на роутере", 6)
            } else reply
        }
        if (token.isBlank()) return Reply(null, "rpcd не вернул токен сессии")
        val out = JSONObject().put("token", token)
        reply.data?.optJSONObject("acls")?.let { out.put("acls", it) }
        return Reply(out, null)
    }

    /**
     * Полный доступ к роутеру по правам входа из ответа login (acls): область с "*",
     * весь корень в области file (записи "/" и "всё под корнем") или группы LuCI у доступа к группе.
     * Так выглядит root; у входа приложения (medvemodem-app) этого нет.
     */
    fun grantsAll(acls: JSONObject?): Boolean {
        if (acls == null) return false
        for (scopeName in acls.keys()) {
            val scope = acls.optJSONObject(scopeName) ?: continue
            val keys = scope.keys().asSequence().toList()
            if (keys.any { it == "*" }) return true
            if (scopeName == "file" && keys.any { it == "/" || it == "/*" }) return true
            if (scopeName == "access-group" && "luci-base" in keys) return true
        }
        return false
    }

    /**
     * Разрешён ли входу запуск программы (file exec). Учитывает маски каталогов
     * ("/bin" + "*" — всё внутри) и ключи с аргументами ("/sbin/ip route show").
     */
    fun allowsExec(acls: JSONObject?, program: String): Boolean {
        val file = acls?.optJSONObject("file") ?: return false
        for (key in file.keys()) {
            val perms = file.optJSONArray(key) ?: continue
            if ((0 until perms.length()).none { perms.optString(it) == "exec" }) continue
            val path = key.substringBefore(' ')
            if (path == "*" || path == "/*" || path == program) return true
            if (path.endsWith("/*") && program.startsWith(path.dropLast(1))) return true
        }
        return false
    }

    /** Произвольный вызов ubus с готовым токеном. */
    fun call(
        baseUrl: String,
        token: String,
        obj: String,
        method: String,
        args: JSONObject? = null,
        timeoutMs: Int = 8000
    ): Reply = post(baseUrl, token, obj, method, args, timeoutMs)

    /**
     * Установка опции UCI и commit.
     * Сигнатура rpcd: set {config, section, values:{option:value}}, затем commit {config}.
     */
    fun uciSet(baseUrl: String, token: String, key: String, value: String): Reply {
        val parts = key.split('.')
        if (parts.size != 3) return Reply(null, "Ключ должен быть вида config.section.option")
        val (cfg, sec, opt) = parts
        val args = JSONObject()
            .put("config", cfg)
            .put("section", sec)
            .put("values", JSONObject().put(opt, value))
        val set = call(baseUrl, token, "uci", "set", args)
        if (!set.ok) return set
        return call(baseUrl, token, "uci", "commit", JSONObject().put("config", cfg))
    }

    private fun post(
        baseUrl: String,
        token: String,
        obj: String,
        method: String,
        args: JSONObject?,
        timeoutMs: Int
    ): Reply {
        val url = rpcUrl(baseUrl) ?: return Reply(null, "Некорректный адрес роутера")
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "call")
            .put("params", org.json.JSONArray().put(token).put(obj).put(method).put(args ?: JSONObject()))
            .toString()

        var conn: HttpURLConnection? = null
        return try {
            conn = RouterNet.open(URL(url)).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "ModemMon/2.2")
            }
            conn.outputStream.use { it.write(body.toByteArray()) }

            val code = conn.responseCode
            val text = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }
            if (code !in 200..299) {
                return Reply(null, "HTTP $code" + if (text.isNotBlank()) ": ${text.take(100)}" else "")
            }
            parse(text)
        } catch (e: IOException) {
            Reply(null, describe(e))
        } catch (e: Exception) {
            Reply(null, describe(e))
        } finally {
            conn?.disconnect()
        }
    }

    private fun parse(text: String): Reply {
        if (text.isBlank()) return Reply(null, "Пустой ответ rpcd")
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            return Reply(null, "rpcd ответил не JSON")
        }
        root.optJSONObject("error")?.let {
            val msg = it.optString("message").ifBlank { "Ошибка JSON-RPC" }
            // -32002 Access denied: истёк токен или метод не входит в права входа
            val noAccess = msg.contains("Access denied", true) || msg.contains("Permission denied", true)
            return if (noAccess) Reply(null, statusText(6), 6, denied = true) else Reply(null, msg)
        }
        val result = root.optJSONArray("result") ?: return Reply(null, "Нет поля result")
        if (result.length() < 1) return Reply(null, "Пустой result")
        val code = result.optInt(0, -1)
        if (code != 0) return Reply(null, statusText(code), code, denied = code == 6)
        val data = result.optJSONObject(1)
        return Reply(data ?: JSONObject(), null)
    }

    private fun rpcUrl(baseUrl: String): String? {
        val base = baseUrl.trim().trimEnd('/').ifBlank { return null }
        val withScheme = if (base.startsWith("http://") || base.startsWith("https://")) base else "http://$base"
        return "$withScheme/ubus"
    }

    /** Коды rpcd для приложения (docs/APP-INTEGRATION.md движка MedveModem). */
    private fun statusText(code: Int): String = when (code) {
        2 -> "Неверный аргумент"
        3 -> "Метод не найден — обновите MedveModem на роутере"
        4 -> "Не найдено на роутере: модем, объект или программа"
        5 -> "Нет данных — повторите позже"
        6 -> "Нет прав: этот вход не разрешает такое действие"
        7 -> "Таймаут операции — повторите позже"
        8 -> "Не поддерживается"
        9 -> "Соединение не установлено"
        10 -> "Ошибка разбора ответа"
        else -> "Ошибка ubus (код $code)"
    }

    private fun describe(e: Throwable): String {
        val m = e.message ?: e.javaClass.simpleName
        return when {
            m.contains("timed out", true) || m.contains("timeout", true) -> "Таймаут: роутер не ответил"
            m.contains("refused", true) -> "Соединение отклонено — rpcd не слушает"
            m.contains("Unable to resolve host", true) -> "Хост не найден"
            m.contains("Network unreachable", true) -> "Сеть недоступна"
            m.contains("Сертификат роутера изменился", true) ->
                "Сертификат роутера изменился — соединение закрыто. Если роутер перепрошит, снимите закрепление в настройках входа"
            m.contains(RouterNet.NOT_LAN, true) -> RouterNet.NOT_LAN
            m.contains("SSLHandshake", true) || m.contains("certificate", true) ->
                "HTTPS: сертификат роутера не принят. Снимите закрепление в настройках входа и попробуйте снова"
            else -> m
        }
    }
}
