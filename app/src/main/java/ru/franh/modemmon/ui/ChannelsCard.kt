package ru.franh.modemmon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ru.franh.modemmon.ui.theme.Accent
import ru.franh.modemmon.ui.theme.Bad
import ru.franh.modemmon.ui.theme.Good
import ru.franh.modemmon.ui.theme.Muted
import ru.franh.modemmon.ui.theme.SurfaceHigh
import ru.franh.modemmon.util.L10n
import ru.franh.modemmon.vm.ModemViewModel
import ru.franh.modemmon.vm.ModemViewModel.Channel
import ru.franh.modemmon.vm.UiState

/**
 * Переключение между модемами: какой канал держит маршрут по умолчанию
 * (основной / резерв). Список каналов — из движка (medvemodem uplink). Переключение —
 * через движок: connect {id, up} подключает выбранный модем и отключает каналы с
 * более высоким приоритетом, трогая только их интерфейсы. Правки метрик и network
 * reload больше нет: reload перезапускает всю сеть и Wi-Fi, на части плат Wi-Fi
 * после него виснет. Подключение модема занимает ~20–40 с.
 */
@Composable
fun ChannelsCard(state: UiState, vm: ModemViewModel) {
    var channels by remember { mutableStateOf(listOf<Channel>()) }
    var switching by remember { mutableStateOf<String?>(null) }             // целевое устройство
    var error by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }

    fun load() {
        vm.loadChannels { list, err ->
            if (list.isNotEmpty()) {
                channels = list
                loaded = true
            }
            // во время переключения ошибки опроса не показываем — канал как раз меняется
            if (err != null && switching == null) error = err
        }
    }

    LaunchedEffect(state.ubus.connected, state.modem.devices.size) {
        if (state.ubus.connected) load()
    }

    // Опрос после запуска переключения: ждём смену основного канала
    LaunchedEffect(switching) {
        val target = switching ?: return@LaunchedEffect
        var waited = 0
        while (waited < 90 && switching != null) {
            delay(3000)
            waited += 3
            vm.loadChannels { list, _ ->
                channels = list
                if (list.firstOrNull { it.carrying }?.dev == target) switching = null
            }
        }
        if (switching != null && waited >= 90) {
            error = L10n.s(
                "Переключение затянулось — проверьте статус каналов",
                "The switch is taking too long — check the channel status"
            )
            switching = null
        }
    }

    fun switchTo(dev: String) {
        val target = channels.firstOrNull { it.dev == dev } ?: return
        error = null
        switching = dev
        vm.switchChannel(target, channels) { err ->
            if (err != null) {
                error = err
                switching = null
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionLabel(L10n.s("Переключение модемов", "Modem switching"))
            Spacer(Modifier.weight(1f))
            if (switching != null) {
                Text(
                    L10n.s("Переключаю на ", "Switching to ") + devLabel(switching!!) + L10n.s("… (~20–40 с)", "… (~20–40 s)"),
                    fontSize = 12.sp, color = Muted
                )
            }
        }

        if (!loaded) {
            Text(L10n.s("Загрузка…", "Loading…"), fontSize = 12.sp, color = Muted)
        } else {
            channels.forEachIndexed { idx, ch ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        ch.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (ch.carrying) L10n.s("основной", "primary") else L10n.s("резерв", "backup"),
                        fontSize = 11.sp,
                        color = if (ch.carrying) Good else Muted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceHigh)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    if (!ch.carrying) {
                        Button(
                            onClick = { switchTo(ch.dev) },
                            enabled = switching == null,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent,
                                contentColor = Color.Black
                            )
                        ) { Text(L10n.s("Сделать основным", "Make primary"), fontSize = 11.sp) }
                    }
                }
            }
            if (channels.isEmpty()) {
                Text(L10n.s("Каналы не найдены — MedveModem не запущен?", "No channels found — is MedveModem running?"), fontSize = 12.sp, color = Muted)
            }
        }

        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, fontSize = 12.sp, color = Bad)
        }

        Text(
            L10n.s(
                "Выбранный модем подключается, каналы с более высоким приоритетом отключаются — только их " +
                    "интерфейсы, без правки метрик и без перезапуска сети. Чтобы вернуть основной, сделайте его основным снова.",
                "The selected modem is brought up and the higher-priority channels are taken down — their interfaces only, " +
                    "no metric changes and no network restart. To return to the main one, make it primary again."
            ),
            fontSize = 11.sp, color = Muted
        )
    }
}

/** Название канала по имени сетевого устройства. */
internal fun devLabel(dev: String): String = when {
    dev.startsWith("wwan") || dev.startsWith("qmi") -> L10n.s("Модем LTE", "LTE modem") + " ($dev)"
    dev.startsWith("usb") -> L10n.s("USB-модем", "USB modem") + " ($dev)"
    dev.startsWith("pppoe") || dev.contains("wan") || dev.startsWith("eth") -> L10n.s("Кабель", "Cable") + " ($dev)"
    else -> dev
}
