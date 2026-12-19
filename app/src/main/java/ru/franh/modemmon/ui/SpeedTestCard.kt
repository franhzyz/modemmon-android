package ru.franh.modemmon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import ru.franh.modemmon.data.EngineSpeedTest
import ru.franh.modemmon.ui.theme.Accent
import ru.franh.modemmon.ui.theme.Bad
import ru.franh.modemmon.ui.theme.Good
import ru.franh.modemmon.ui.theme.Muted
import ru.franh.modemmon.ui.theme.SurfaceHigh
import ru.franh.modemmon.util.Fmt
import ru.franh.modemmon.util.L10n
import ru.franh.modemmon.vm.ModemViewModel
import ru.franh.modemmon.vm.UiState
import kotlin.coroutines.resume

/**
 * Спидтест силами движка MedveModem (/usr/libexec/medvemodem/bg speedtest <ключ> <netdev>):
 * замер идёт в фоне на роутере через выбранный канал, приложение опрашивает результат.
 * Движок пробует Яндекс.Интернетометр, затем резервные серверы. Этим же вызовом пользуется
 * LuCI, и он разрешён входу приложения — своих скриптов на роутер не нужно.
 * Тест тратит 30–100 МБ трафика модема: перед запуском спрашиваем.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeedTestCard(state: UiState, vm: ModemViewModel) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf("") }
    var outcome by remember { mutableStateOf<EngineSpeedTest.Outcome?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var iface by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(listOf<String>()) }

    // Каналы замера: сетевые устройства модемов движка; кабельные — только администратору
    LaunchedEffect(state.ubus.connected, state.access.admin, state.modem.devices.size) {
        if (!state.ubus.connected) return@LaunchedEffect
        found = state.modem.devices.mapNotNull { it.netdev }
        vm.loadChannels { list, _ ->
            val wired = if (state.access.admin) {
                list.filter { it.deviceId == null }.map { it.dev }
            } else emptyList()
            found = (found + wired).filter { it.isNotBlank() }
        }
        if (state.access.admin) {
            val listReq = JSONObject().put("command", "/bin/sh").put(
                "params", JSONArray().put("-c").put(
                    "ip -o link show | awk -F': ' '{print \$2}' | " +
                        "grep -E '^(pppoe|wwan|usb|qmi|wan)' | grep -v '@'; exit 0"
                )
            )
            vm.ubusCall("file", "exec", listReq) { reply ->
                val names = reply.data?.optString("stdout").orEmpty()
                    .trim().split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                if (names.isNotEmpty()) found = (found + names).filter { it.isNotBlank() }
            }
        }
    }
    val ifaces = found.distinct().take(8)
    // выбранный канал: иначе первый из найденных
    val selected = if (iface in ifaces) iface else ifaces.firstOrNull().orEmpty()

    fun ifaceLabel(n: String): String = when {
        n.startsWith("wwan") || n.startsWith("qmi") || n.startsWith("usb") -> L10n.s("Модем", "Modem") + " ($n)"
        else -> n
    }

    fun runTest() {
        val netdev = selected.ifBlank { return }
        busy = true
        phase = L10n.s("Запуск…", "Starting…")
        outcome = null
        error = null
        vm.speedStart(netdev) { err ->
            if (err != null) {
                error = err
                phase = ""
                busy = false
                return@speedStart
            }
            phase = L10n.s("Замер идёт (~20 с)…", "Measuring (~20 s)…")
            scope.launch {
                // опрос раз в 2 с, до ~80 с
                repeat(40) {
                    delay(2000)
                    val (running, o) = suspendCancellableCoroutine<Pair<Boolean, EngineSpeedTest.Outcome?>> { cont ->
                        vm.speedPoll { r, res ->
                            if (cont.isActive) cont.resume(r to res)
                        }
                    }
                    if (o != null) {
                        outcome = o
                        o.error?.let { error = it }
                        busy = false
                        phase = ""
                        return@launch
                    }
                    if (!running) {
                        error = L10n.s("Замер не завершился", "The test did not finish")
                        busy = false
                        phase = ""
                        return@launch
                    }
                }
                error = L10n.s("Не дождались результата замера (таймаут)", "Timed out waiting for the test result")
                busy = false
                phase = ""
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionLabel(L10n.s("Спидтест", "Speed test"))
            Spacer(Modifier.weight(1f))
            if (busy) Text(phase, fontSize = 12.sp, color = Muted)
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ifaces.forEach { n ->
                Button(
                    onClick = { iface = n },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (selected == n) Accent else SurfaceHigh,
                        contentColor = if (selected == n) Color.Black else Accent
                    )
                ) { Text(ifaceLabel(n), fontSize = 12.sp) }
            }
        }

        Spacer(Modifier.height(10.dp))

        Button(
            onClick = { confirm = true },
            enabled = !busy && ifaces.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
            modifier = Modifier.fillMaxWidth()
        ) { Text(L10n.s("Запустить спидтест", "Start speed test"), fontWeight = FontWeight.SemiBold) }
        if (ifaces.isEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                L10n.s("Нет каналов для замера: нет входа в роутер либо модем не подключён", "No channel to measure: not logged in or the modem is not connected"),
                fontSize = 11.sp, color = Muted
            )
        }

        outcome?.let { o ->
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceHigh)
                    .padding(10.dp)
            ) {
                ResultRow(L10n.s("Скачивание", "Download"), speedText(o.downAvg, o.downPeak), Good)
                Spacer(Modifier.height(4.dp))
                ResultRow(L10n.s("Отдача", "Upload"), speedText(o.upAvg, o.upPeak), Accent)
                val used = listOfNotNull(o.downBytes, o.upBytes).sum()
                if (used > 0) {
                    Spacer(Modifier.height(4.dp))
                    ResultRow(L10n.s("Трафик теста", "Test traffic"), Fmt.bytes(used), Muted)
                }
                o.server?.let {
                    Spacer(Modifier.height(4.dp))
                    ResultRow(L10n.s("Сервер", "Server"), it, Muted)
                }
            }
        }

        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, fontSize = 12.sp, color = Bad)
        }

        Spacer(Modifier.height(4.dp))
        Text(
            L10n.s(
                "Замер с роутера через выбранный канал (Яндекс.Интернетометр, при недоступности — резервные серверы). " +
                    "~20 с и 30–100 МБ трафика модема: при лимитном тарифе это заметно.",
                "Measured on the router through the selected channel (Yandex Internetometer, reserve servers otherwise). " +
                    "~20 s and 30–100 MB of modem traffic: noticeable on a limited plan."
            ),
            fontSize = 11.sp, color = Muted
        )
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(L10n.s("Запустить тест скорости?", "Start the speed test?")) },
            text = {
                Text(
                    L10n.s(
                        "Тест идёт ~20 с и тратит 30–100 МБ трафика модема через ${ifaceLabel(selected)}. " +
                            "При лимитном тарифе проверьте остаток.",
                        "The test takes ~20 s and uses 30–100 MB of modem traffic through ${ifaceLabel(selected)}. " +
                            "On a limited plan check the remaining quota."
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    runTest()
                }) { Text(L10n.s("Запустить", "Start")) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(L10n.s("Отмена", "Cancel"), color = Muted) }
            }
        )
    }
}

/** «средняя / пиковая» Мбит/с. */
private fun speedText(avg: Double?, peak: Double?): String? {
    val a = avg ?: return null
    val p = peak ?: return String.format(java.util.Locale.US, "%.1f", a)
    return String.format(java.util.Locale.US, "%.1f / %.1f", a, p)
}

@Composable
private fun ResultRow(label: String, value: String?, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, color = Muted, modifier = Modifier.width(130.dp))
        Text(
            value ?: "—",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            fontFamily = FontFamily.Monospace
        )
    }
}
