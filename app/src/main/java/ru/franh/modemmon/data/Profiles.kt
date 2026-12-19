package ru.franh.modemmon.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Сохранённый роутер: имя, адрес и вход.
 * Секреты (пароль, токен телеметрии) лежат только шифром Android Keystore ([Vault]);
 * бэкап приложения выключен — в обычных настройках остаётся лишь адрес и логин.
 */
data class RouterProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val user: String = Ubus.APP_USER,
    /** Режим администратора: вход с полными правами роутера. По умолчанию выключен. */
    val admin: Boolean = false,
    /** Пароль входа шифром Keystore; null — не сохранён, вводится при каждом запуске. */
    val passEnc: String? = null,
    /** Токен CGI телеметрии шифром Keystore — запасной источник данных без входа. */
    val tokenEnc: String? = null
) {
    val isAdmin: Boolean get() = admin || user == "root"
    val hasPassword: Boolean get() = passEnc != null

    fun password(): String? = passEnc?.let { Vault.decrypt(it) }
    fun token(): String? = tokenEnc?.let { Vault.decrypt(it) }

    fun withPassword(password: String?): RouterProfile =
        copy(passEnc = password?.takeIf { it.isNotBlank() }?.let { Vault.encrypt(it) })

    fun withToken(token: String?): RouterProfile =
        copy(tokenEnc = token?.takeIf { it.isNotBlank() }?.let { Vault.encrypt(it) })
}

/** Профили роутеров в SharedPreferences (тот же файл, что и настройки). */
class Profiles(context: Context) {

    private val sp: SharedPreferences =
        context.getSharedPreferences("modemmon", Context.MODE_PRIVATE)

    fun list(): List<RouterProfile> {
        val raw = sp.getString(KEY_LIST, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").ifBlank { return@mapNotNull null }
                RouterProfile(
                    id = id,
                    name = o.optString("name").ifBlank { o.optString("baseUrl") },
                    baseUrl = o.optString("baseUrl"),
                    user = o.optString("user").ifBlank { Ubus.APP_USER },
                    admin = o.optBoolean("admin"),
                    passEnc = o.optString("pass_enc").ifBlank { null },
                    tokenEnc = o.optString("token_enc").ifBlank { null }
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(list: List<RouterProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("baseUrl", p.baseUrl)
                    .put("user", p.user)
                    .put("admin", p.isAdmin)
                    .put("pass_enc", p.passEnc)
                    .put("token_enc", p.tokenEnc)
            )
        }
        sp.edit().putString(KEY_LIST, arr.toString()).apply()
    }

    /** Добавляет или заменяет профиль по id. */
    fun upsert(profile: RouterProfile) {
        val cur = list().toMutableList()
        val idx = cur.indexOfFirst { it.id == profile.id }
        if (idx >= 0) cur[idx] = profile else cur.add(profile)
        save(cur)
    }

    fun remove(id: String) {
        save(list().filterNot { it.id == id })
        if (activeId() == id) sp.edit().remove(KEY_ACTIVE).apply()
    }

    fun activeId(): String? = sp.getString(KEY_ACTIVE, null)

    fun setActive(id: String) {
        sp.edit().putString(KEY_ACTIVE, id).apply()
    }

    /**
     * Прежние версии держали пароль открытым текстом в настройках (ubus_user / ubus_pass).
     * Переносим его в профиль шифром Keystore и затираем открытую копию.
     */
    fun migrateLegacy(baseUrl: String): RouterProfile? {
        val user = sp.getString("ubus_user", null)
        val pass = sp.getString("ubus_pass", null)
        if (user == null && pass == null) return null
        sp.edit().remove("ubus_user").remove("ubus_pass").apply()
        if (user.isNullOrBlank() || pass.isNullOrBlank()) return null
        val base = baseUrl.trim().trimEnd('/')
        val existing = list().firstOrNull { it.baseUrl.trim().trimEnd('/') == base }
        val p = (existing ?: RouterProfile(
            id = UUID.randomUUID().toString(),
            name = "Роутер",
            baseUrl = base.ifBlank { "http://192.168.2.1" }
        )).copy(user = user).withPassword(pass)
        upsert(p)
        if (activeId() == null) setActive(p.id)
        return p
    }

    companion object {
        private const val KEY_LIST = "profiles"
        private const val KEY_ACTIVE = "profile_active"
    }
}
