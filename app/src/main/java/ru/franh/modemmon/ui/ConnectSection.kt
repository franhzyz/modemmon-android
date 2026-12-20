package ru.franh.modemmon.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import ru.franh.modemmon.DebugLaunch
import ru.franh.modemmon.data.RouterProfile
import ru.franh.modemmon.data.TlsPins
import ru.franh.modemmon.data.Ubus
import ru.franh.modemmon.ui.theme.Accent
import ru.franh.modemmon.ui.theme.Bad
import ru.franh.modemmon.ui.theme.Good
import ru.franh.modemmon.ui.theme.Muted
import ru.franh.modemmon.ui.theme.Outline
import ru.franh.modemmon.ui.theme.SurfaceHigh
import ru.franh.modemmon.util.L10n
import ru.franh.modemmon.vm.ModemViewModel
import ru.franh.modemmon.vm.UiState
import java.util.UUID

/**
 * Профили роутеров и вход в роутер.
 *
 * Основной вход — `medvemodem-app`: его создаёт одна кнопка в LuCI («Приложение на телефоне»),
 * он даёт только модем (сигнал, соты, антенны, SMS, USSD, полосы, AT по галочке) без shell и файлов.
 * Режим администратора (root — полный доступ администратора) выключен по умолчанию и включается с явным предупреждением.
 * Пароли хранятся только шифром Android Keystore и в состоянии интерфейса не лежат.
 */
@Composable
fun ConnectSection(state: UiState, vm: ModemViewModel) {
    var editing by remember { mutableStateOf<RouterProfile?>(null) }
    var creating by remember { mutableStateOf(false) }

    CardBox {
        SectionLabel(L10n.s("Роутеры", "Routers"))
        Text(
            L10n.s(
                "Сохранённые адреса. Активный подставляется в опрос модема и в сеанс управления.",
                "Saved addresses. The active one is used for the modem polling and the control session."
            ),
            color = Muted,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
        Spacer(Modifier.height(10.dp))

        if (state.profiles.isEmpty()) {
            Text(L10n.s("Пока нет профилей — добавьте первый.", "No profiles yet — add the first one."), color = Muted, fontSize = 12.sp)
        } else {
            state.profiles.forEach { p ->
                ProfileRow(
                    profile = p,
                    active = p.id == state.activeProfileId,
                    onSelect = { vm.selectProfile(p.id) },
                    onEdit = { editing = p },
                    onDelete = { vm.deleteProfile(p.id) }
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { creating = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = SurfaceHigh, contentColor = Accent)
        ) {
            Text(L10n.s("Добавить роутер", "Add router"), fontWeight = FontWeight.SemiBold)
        }
    }

    Spacer(Modifier.height(8.dp))

    UbusLoginCard(state, vm)

    if (creating || editing != null) {
        ProfileDialog(
            initial = editing,
            onDismiss = { creating = false; editing = null },
            onSave = { p ->
                vm.saveProfile(p)
                creating = false
                editing = null
            }
        )
    }
}

@Composable
private fun ProfileRow(
    profile: RouterProfile,
    active: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) Accent.copy(alpha = 0.10f) else SurfaceHigh)
            .border(1.dp, if (active) Accent.copy(alpha = 0.5f) else Outline, RoundedCornerShape(12.dp))
            .clickable { onSelect() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(if (active) Accent else Outline)
        )
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                profile.name,
                fontSize = 14.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                buildString {
                    append(profile.baseUrl.removePrefix("https://").removePrefix("http://")).append(" · ").append(profile.user)
                    if (profile.isAdmin) append(" · ").append(L10n.s("админ", "admin"))
                    if (!profile.hasPassword) append(" · ").append(L10n.s("без пароля", "no password"))
                },
                color = Muted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        TextButton(onClick = onEdit) { Text(L10n.s("Изменить", "Edit"), fontSize = 12.sp, color = Accent) }
        TextButton(onClick = onDelete) { Text(L10n.s("Удалить", "Delete"), fontSize = 12.sp, color = Bad) }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun UbusLoginCard(state: UiState, vm: ModemViewModel) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var code by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf(state.settings.baseUrl) }
    var user by remember { mutableStateOf(Ubus.APP_USER) }
    var password by remember { mutableStateOf("") }
    var rememberPass by remember { mutableStateOf(true) }
    var adminOpen by remember { mutableStateOf(false) }
    var adminUser by remember { mutableStateOf("root") }
    var adminPassword by remember { mutableStateOf("") }
    var rememberAdmin by remember { mutableStateOf(false) }
    var confirmAdmin by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    // Код из LuCI — одна строка JSON; проверяем формат и обязательные поля
    val looksLikeCode = code.trim().startsWith("{")
    val parsed = remember(code) { vm.parseAppCode(code) }
    val codeError = remember(code) { if (looksLikeCode && parsed == null) vm.lastCodeError else null }
    val httpBase = (parsed?.first ?: url).trim()
    val plainHttp = httpBase.startsWith("http://", ignoreCase = true)

    fun connect(admin: Boolean, fromCode: Triple<String, String, String>? = parsed) {
        // Код с входом root (или иным, не приложения) — только через режим администратора,
        // с предупреждением: отсканированный QR не должен молча давать полные права
        if (!admin && fromCode != null && fromCode.second != Ubus.APP_USER) {
            adminUser = fromCode.second
            adminPassword = fromCode.third
            adminOpen = true
            confirmAdmin = true
            return
        }
        val base: String
        val login: String
        val pass: String
        if (!admin && fromCode != null) {
            base = fromCode.first; login = fromCode.second; pass = fromCode.third
        } else {
            base = (if (admin) httpBase else url).trim()
            login = (if (admin) adminUser else user).trim()
            pass = if (admin) adminPassword else password
        }
        if (base.isBlank() || login.isBlank() || pass.isEmpty()) return
        vm.updateSettings(state.settings.copy(baseUrl = base))
        vm.login(base, login, pass, remember = if (admin) rememberAdmin else rememberPass, admin = admin)
        if (admin) adminPassword = ""
    }

    // Отсканированный QR — та же строка кода, что напечатана под ним в LuCI: сразу подключаемся
    fun applyScanned(raw: String) {
        code = raw.trim()
        val parsedNow = vm.parseAppCode(code)
        if (parsedNow != null && !state.ubus.busy) connect(admin = false, fromCode = parsedNow)
    }
    val scanQr = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents?.trim().orEmpty()
        if (text.isNotEmpty()) applyScanned(text)
    }

    // Отладочная сборка: сканер или готовый код параметрами запуска (проверка вёрстки с ПК)
    LaunchedEffect(Unit) {
        DebugLaunch.qr?.let { raw ->
            DebugLaunch.qr = null
            applyScanned(raw)
        }
        if (DebugLaunch.scan) {
            DebugLaunch.scan = false
            scanQr.launch(qrScanOptions())
        }
    }

    CardBox {
        SectionLabel(L10n.s("Вход в роутер", "Router login"))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (state.ubus.connected) Good else Outline)
            )
            Spacer(Modifier.size(8.dp))
            Text(
                when {
                    state.ubus.busy -> L10n.s("Подключаюсь…", "Connecting…")
                    state.ubus.connected -> if (state.access.admin) L10n.s("Сессия открыта · администратор", "Session open · administrator")
                    else L10n.s("Сессия открыта · только модем", "Session open · modem only")
                    else -> L10n.s("Нет сессии", "No session")
                },
                fontSize = 12.sp,
                color = if (state.ubus.connected) Good else Muted
            )
        }

        state.ubus.message?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                it,
                fontSize = 12.sp,
                color = if (state.ubus.ok || state.ubus.connected) Good else Bad
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            L10n.s(
                "Вход для приложения (без root): в LuCI откройте MedveModem → Настройки → Уведомления → «Приложение на телефоне» → «Включить доступ» (при необходимости отметьте «Разрешить AT-команды») и отсканируйте QR-код камерой — или перенесите код ниже. Даёт только модем: сигнал, соты, антенны, SMS, USSD, полосы, тест скорости.",
                "App login (no root): in LuCI open MedveModem → Settings → Notifications → “Phone app” → enable access (tick “Allow AT commands” if needed) and scan the QR code with the camera — or bring the code below. It gives the modem only: signal, cells, antennas, SMS, USSD, bands, speed test."
            ),
            color = Muted,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { scanQr.launch(qrScanOptions()) },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = SurfaceHigh, contentColor = Accent)
        ) {
            Text(L10n.s("Сканировать QR-код из LuCI", "Scan the QR code from LuCI"), fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text(L10n.s("Код из LuCI (строка под QR-кодом)", "Code from LuCI (line under the QR code)")) },
            placeholder = { Text("{\"medvemodem\":1,\"url\":\"http://192.168.1.1\",…}") },
            minLines = 2,
            maxLines = 4,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                clipboard.getText()?.text?.let { code = it.trim() }
            }) { Text(L10n.s("Вставить", "Paste"), fontSize = 12.sp, color = Accent) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { manual = !manual }) {
                Text(
                    if (manual) L10n.s("Скрыть ручной ввод", "Hide manual entry")
                    else L10n.s("Ввести вручную", "Enter manually"),
                    fontSize = 12.sp, color = Accent
                )
            }
        }
        if (parsed != null) {
            Text(
                L10n.s("Код в порядке: ", "Code OK: ") + parsed.first + " · " + parsed.second +
                    " · " + L10n.s("пароль ", "password ") + parsed.third.length + ' ' +
                    L10n.s("зн.", "chars"),
                fontSize = 12.sp, color = Good
            )
        } else if (codeError != null) {
            Text(codeError, fontSize = 12.sp, color = Bad)
        }

        if (manual) {
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(L10n.s("Адрес", "Address")) },
                placeholder = { Text("192.168.2.1") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text(L10n.s("Логин", "Login")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(L10n.s("Пароль", "Password")) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(4.dp))
        CheckRow(
            L10n.s("Запомнить пароль", "Remember password"),
            L10n.s(
                "Шифр в хранилище ключей Android; в резервные копии не попадает.",
                "Encrypted in the Android Keystore; never included in backups."
            ),
            rememberPass
        ) { rememberPass = it }

        if (plainHttp) {
            Spacer(Modifier.height(4.dp))
            Text(
                L10n.s(
                    "Адрес по http://: пароль и сеанс идут по сети без шифрования — только в своей локальной сети. Для доступа извне используйте https:// или VPN.",
                    "http:// address: the password and the session travel unencrypted — use it in your own LAN only. For remote access use https:// or a VPN."
                ),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = Muted
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { connect(admin = false) },
                modifier = Modifier.weight(1f),
                enabled = !state.ubus.busy && (parsed != null || (manual && url.isNotBlank() && user.isNotBlank() && password.isNotEmpty())),
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Text(L10n.s("Подключить", "Connect"), fontWeight = FontWeight.SemiBold)
            }
            if (state.ubus.connected) {
                Button(
                    onClick = { vm.ubusLogout() },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = SurfaceHigh, contentColor = Muted)
                ) {
                    Text(L10n.s("Выйти", "Sign out"))
                }
            }
        }

        if (state.ubus.connected && state.access.savedPassword) {
            TextButton(onClick = { vm.forgetPassword() }) {
                Text(L10n.s("Удалить сохранённый пароль", "Delete the saved password"), fontSize = 12.sp, color = Muted)
            }
        }

        notice?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, fontSize = 12.sp, color = Muted)
        }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = {
            TlsPins.clear(context)
            notice = L10n.s("Закреплённые сертификаты HTTPS сброшены", "Pinned HTTPS certificates cleared")
        }) {
            Text(L10n.s("Сбросить закреплённые сертификаты HTTPS", "Reset pinned HTTPS certificates"), fontSize = 12.sp, color = Muted)
        }

        // ---- Режим администратора: выключен по умолчанию ----
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = { adminOpen = !adminOpen }) {
            Text(
                (if (adminOpen) "▾ " else "▸ ") + L10n.s("Режим администратора (root)", "Administrator mode (root)"),
                fontSize = 13.sp, color = Accent, fontWeight = FontWeight.SemiBold
            )
        }
        if (adminOpen) {
            Text(
                L10n.s(
                    "Полный доступ к роутеру с правами root (эквивалент администратора): терминал, файлы, сеть, Wi-Fi, службы, Forkop. Нужен только для разделов администратора; изолированный доступ — у входа для приложения выше, для модема его хватает. Пароль root не сохраняется, пока вы сами не поставите галочку.",
                    "Full access to the router with root rights (the administrator equivalent): terminal, files, network, Wi-Fi, services, Forkop. Needed for the administrator sections only; isolated access is the app login above, and it is enough for the modem. The root password is not saved unless you tick it yourself."
                ),
                fontSize = 12.sp, lineHeight = 17.sp, color = Bad
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = adminUser,
                onValueChange = { adminUser = it },
                label = { Text(L10n.s("Пользователь", "Username")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = adminPassword,
                onValueChange = { adminPassword = it },
                label = { Text(L10n.s("Пароль администратора", "Administrator password")) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(2.dp))
            CheckRow(
                L10n.s("Запомнить пароль root", "Remember the root password"),
                L10n.s(
                    "Шифром Keystore, без бэкапа. По умолчанию пароль вводится при каждом запуске.",
                    "Encrypted with the Keystore, no backup. By default the password is typed at every start."
                ),
                rememberAdmin
            ) { rememberAdmin = it }
            if (state.access.admin) {
                TextButton(onClick = {
                    vm.syncTelemetryToken { err ->
                        notice = err ?: L10n.s(
                            "Токен CGI телеметрии сохранён в профиле: CGI теперь отвечает только с ним",
                            "The telemetry CGI token is saved in the profile: the CGI answers with it only"
                        )
                    }
                }) {
                    Text(L10n.s("Закрыть CGI телеметрии токеном и сохранить его", "Protect the telemetry CGI with a token and save it"), fontSize = 12.sp, color = Accent)
                }
            }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { confirmAdmin = true },
                enabled = !state.ubus.busy && adminPassword.isNotEmpty() && (url.isNotBlank() || parsed != null),
                colors = ButtonDefaults.buttonColors(containerColor = SurfaceHigh, contentColor = Accent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(L10n.s("Войти как администратор", "Sign in as administrator"), fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (confirmAdmin) {
        AlertDialog(
            onDismissRequest = { confirmAdmin = false },
            title = { Text(L10n.s("Режим администратора", "Administrator mode")) },
            text = {
                Text(
                    L10n.s(
                        "Приложение получит полный контроль над роутером с правами $adminUser (включая терминал и правку файлов). Включайте только для роутера, которым управляете сами. По http:// пароль уходит в сеть открытым текстом.",
                        "The app will get full control over the router as $adminUser, including the terminal and file editing. Enable it only for a router you administer yourself. Over http:// the password goes onto the network in clear text."
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmAdmin = false
                    connect(admin = true)
                }) { Text(L10n.s("Войти", "Sign in"), color = Bad) }
            },
            dismissButton = {
                TextButton(onClick = { confirmAdmin = false }) { Text(L10n.s("Отмена", "Cancel"), color = Muted) }
            }
        )
    }
}

/** Сканер из библиотеки ZXing: только QR-коды, без звука, в любой ориентации экрана. */
private fun qrScanOptions(): ScanOptions = ScanOptions()
    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
    .setPrompt(L10n.s("Наведите камеру на QR-код в LuCI", "Point the camera at the QR code in LuCI"))
    .setBeepEnabled(false)
    .setOrientationLocked(false)

@Composable
private fun CheckRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.size(4.dp))
        Column {
            Text(title, fontSize = 13.sp)
            Text(subtitle, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ProfileDialog(
    initial: RouterProfile?,
    onDismiss: () -> Unit,
    onSave: (RouterProfile) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var baseUrl by remember { mutableStateOf(initial?.baseUrl ?: "http://192.168.2.1") }
    var user by remember { mutableStateOf(initial?.user ?: Ubus.APP_USER) }
    var admin by remember { mutableStateOf(initial?.admin ?: false) }

    val valid = baseUrl.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) L10n.s("Новый роутер", "New router") else L10n.s("Изменить роутер", "Edit router")) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(L10n.s("Название", "Name")) },
                    placeholder = { Text(L10n.s("Домашний", "Home")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(L10n.s("Адрес", "Address")) },
                    placeholder = { Text("192.168.2.1") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text(L10n.s("Логин", "Login")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { admin = !admin },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = admin, onCheckedChange = { admin = it })
                    Text(L10n.s("Режим администратора", "Administrator mode"), fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val p = RouterProfile(
                        id = initial?.id ?: UUID.randomUUID().toString(),
                        name = name.trim().ifBlank { baseUrl.trim() },
                        baseUrl = baseUrl.trim(),
                        user = user.trim().ifBlank { Ubus.APP_USER },
                        admin = admin,
                        passEnc = initial?.passEnc,
                        tokenEnc = initial?.tokenEnc
                    )
                    onSave(p)
                },
                enabled = valid
            ) { Text(L10n.s("Сохранить", "Save")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(L10n.s("Отмена", "Cancel"), color = Muted) }
        }
    )
}
