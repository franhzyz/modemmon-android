package ru.franh.modemmon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import ru.franh.modemmon.ui.theme.Warn
import ru.franh.modemmon.util.L10n
import ru.franh.modemmon.vm.ModemViewModel
import ru.franh.modemmon.vm.ModemViewModel.Channel
import ru.franh.modemmon.vm.UiState

/** Действие над каналом, которое ждёт результата опроса. */
private enum class ChannelAction { ON, OFF, SWITCH }

private data class PendingAction(val dev: String, val action: ChannelAction)

/**
 * Каналы интернета: кто ведёт трафик, кто в резерве и кто отключён. Список — из движка
 * (medvemodem uplink), по метрике.
 *
 * Действия — модемы через connect {id, up} движка (трогается только интерфейс этого модема),
 * кабельные через network.interface up/down (режим администратора):
 *  - «Вести через этот» — переключение в один тап: выбранный канал подключается, каналы
 *    выше по приоритету отключаются;
 *  - «Отключить» / «Подключить» — один канал, как в LuCI.
 * Это не смена приоритета с горячим резервом: после отключения автозапуск интерфейса остаётся
 * выключенным, движок не поднимает его сам — отключённый модем не станет резервом, пока его
 * не подключат. Поэтому оба отключающих действия идут после подтверждения.
 * Подключение модема занимает ~20–40 с.
 */
@Composable
fun ChannelsCard(state: UiState, vm: ModemViewModel) {
    var channels by remember { mutableStateOf(listOf<Channel>()) }
    var pending by remember { mutableStateOf<PendingAction?>(null) }
    var confirmOff by remember { mutableStateOf<Channel?>(null) }         // канал в диалоге «Отключить»
    var confirmSwitch by remember { mutableStateOf<Channel?>(null) }      // канал в диалоге «Вести через этот»
    var error by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }

    fun load() {
        vm.loadChannels { list, err ->
            if (err == null) {
                channels = list
                loaded = true
            }
            // пока меняется состояние канала, ошибки опроса не показываем
            if (err != null && pending == null) error = err
        }
    }

    LaunchedEffect(state.ubus.connected, state.modem.devices.size) {
        if (state.ubus.connected) load()
    }

    // Опрос после действия: ждём, пока канал придёт в нужное состояние
    LaunchedEffect(pending) {
        val act = pending ?: return@LaunchedEffect
        var waited = 0
        while (waited < 90 && pending != null) {
            delay(3000)
            waited += 3
            vm.loadChannels { list, _ ->
                if (list.isNotEmpty()) channels = list
                val ch = list.firstOrNull { it.dev == act.dev }
                val done = when (act.action) {
                    ChannelAction.SWITCH -> ch?.carrying == true
                    ChannelAction.ON -> ch?.paused == false
                    ChannelAction.OFF -> ch?.paused == true
                }
                if (done) pending = null
            }
        }
        if (pending != null) {
            error = L10n.s(
                "Изменение затянулось — проверьте статус каналов",
                "The change is taking too long — check the channel status"
            )
            pending = null
        }
    }

    val onDone: (String?) -> Unit = { err ->
        if (err != null) {
            error = err
            pending = null
        }
    }

    fun apply(ch: Channel, action: ChannelAction) {
        error = null
        pending = PendingAction(ch.dev, action)
        when (action) {
            ChannelAction.ON -> vm.setChannel(ch, up = true, onDone = onDone)
            ChannelAction.OFF -> vm.setChannel(ch, up = false, onDone = onDone)
            ChannelAction.SWITCH -> vm.switchChannel(ch, channels, onDone = onDone)
        }
    }

    // Кабельные каналы в списке есть, а вход не администратор — кнопки у них неактивны
    val wiredLocked = !state.access.admin && channels.any { it.deviceId == null }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionLabel(L10n.s("Каналы интернета", "Internet channels"))
            Spacer(Modifier.weight(1f))
            pending?.let { act ->
                val title = channels.firstOrNull { it.dev == act.dev }?.title ?: devLabel(act.dev)
                Text(
                    when (act.action) {
                        ChannelAction.ON -> L10n.s("Подключаю ", "Turning on ") + title + L10n.s("… (~20–40 с)", "… (~20–40 s)")
                        ChannelAction.OFF -> L10n.s("Отключаю ", "Turning off ") + title + "…"
                        ChannelAction.SWITCH -> L10n.s("Веду трафик через ", "Carrying the traffic through ") + title +
                            L10n.s("… (~20–40 с)", "… (~20–40 s)")
                    },
                    fontSize = 12.sp, color = Muted
                )
            }
        }

        if (!loaded) {
            Text(L10n.s("Загрузка…", "Loading…"), fontSize = 12.sp, color = Muted)
        } else {
            channels.forEach { ch ->
                // что отключит «Вести через этот»; если нечего — остаётся просто «Подключить»
                val toOff = vm.channelsToOff(ch, channels)
                val canTouch = pending == null && (ch.deviceId != null || state.access.admin)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            ch.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            channelState(ch),
                            fontSize = 11.sp,
                            color = when {
                                ch.role == "carrying" -> Good
                                ch.paused || ch.carrying || ch.role == "backup_not_ready" -> Warn
                                else -> Muted
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(SurfaceHigh)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (ch.actionable) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            if (!ch.carrying && toOff.isNotEmpty()) {
                                ChannelButton(
                                    L10n.s("Вести через этот", "Carry here"),
                                    container = Accent, content = Color.Black, enabled = canTouch
                                ) { confirmSwitch = ch }
                                Spacer(Modifier.width(8.dp))
                            }
                            if (ch.paused) {
                                ChannelButton(
                                    L10n.s("Подключить", "Turn on"),
                                    container = SurfaceHigh, content = Accent, enabled = canTouch
                                ) { apply(ch, ChannelAction.ON) }
                            } else {
                                ChannelButton(
                                    L10n.s("Отключить", "Turn off"),
                                    container = SurfaceHigh, content = Bad, enabled = canTouch
                                ) { confirmOff = ch }
                            }
                        }
                    }
                }
            }
            if (channels.isEmpty()) {
                // Пустой ответ движка — это не «не запущен» (тогда вызов кончается ошибкой и она показана выше)
                Text(
                    L10n.s(
                        "Каналы не найдены: MedveModem не видит ни модемов, ни кабельных каналов",
                        "No channels found: MedveModem sees neither modems nor wired channels"
                    ),
                    fontSize = 12.sp, color = Muted
                )
            }
        }

        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, fontSize = 12.sp, color = Bad)
        }

        Text(
            L10n.s(
                "«Вести через этот» подключает канал и отключает те, что выше по приоритету: они не включатся сами и резервом не станут. " +
                    "«Отключить» и «Подключить» меняют один канал. Метрики приложение не меняет." +
                    if (wiredLocked) " Кабельные каналы — только в режиме администратора." else "",
                "“Carry here” turns the channel on and turns off the higher-priority ones: they do not come back by themselves and are no backup. " +
                    "“Turn off” and “Turn on” change one channel only. The app changes no metrics." +
                    if (wiredLocked) " Wired channels: administrator mode only." else ""
            ),
            fontSize = 11.sp, lineHeight = 15.sp, color = Muted
        )
    }

    confirmOff?.let { ch ->
        AlertDialog(
            onDismissRequest = { confirmOff = null },
            title = { Text(L10n.s("Отключить «${ch.title}»?", "Turn off “${ch.title}”?")) },
            text = { Text(offWarning(ch, channels), fontSize = 13.sp, lineHeight = 18.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmOff = null
                    apply(ch, ChannelAction.OFF)
                }) { Text(L10n.s("Отключить", "Turn off"), color = Bad) }
            },
            dismissButton = {
                TextButton(onClick = { confirmOff = null }) { Text(L10n.s("Отмена", "Cancel"), color = Muted) }
            }
        )
    }

    confirmSwitch?.let { ch ->
        AlertDialog(
            onDismissRequest = { confirmSwitch = null },
            title = { Text(L10n.s("Вести трафик через «${ch.title}»?", "Carry the traffic through “${ch.title}”?")) },
            text = {
                Text(
                    switchWarning(ch, vm.channelsToOff(ch, channels)),
                    fontSize = 13.sp, lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmSwitch = null
                    apply(ch, ChannelAction.SWITCH)
                }) { Text(L10n.s("Вести через этот", "Carry here"), color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { confirmSwitch = null }) { Text(L10n.s("Отмена", "Cancel"), color = Muted) }
            }
        )
    }
}

/** Компактная кнопка действия канала. */
@Composable
private fun ChannelButton(
    text: String,
    container: Color,
    content: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.height(32.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content)
    ) {
        Text(text, fontSize = 11.sp, maxLines = 1, softWrap = false)
    }
}

/**
 * Подпись состояния канала. Роли — словарь самого движка (common.js его LuCI): carrying, limited,
 * limited_tunnel, no_internet — через канал идёт трафик; backup_* — резерв; checking, down.
 */
internal fun channelState(ch: Channel): String = when {
    ch.absent -> L10n.s("модем отсутствует", "modem absent")
    ch.paused -> L10n.s("отключён", "off")
    ch.role == "carrying" -> L10n.s("ведёт трафик", "active")
    ch.role == "no_internet" -> L10n.s("ведёт, нет интернета", "active, no internet")
    ch.role == "limited" || ch.role == "limited_tunnel" -> L10n.s("ведёт, только белый список", "active, whitelist only")
    ch.role == "checking" -> L10n.s("проверяется", "being checked")
    ch.role == "down" -> L10n.s("нет соединения", "no session")
    ch.role == "backup_not_ready" -> L10n.s("резерв, не готов", "backup, not ready")
    else -> L10n.s("резерв", "backup")
}

/** Текст подтверждения «Отключить»: что подхватит трафик и что канал сам не вернётся. */
private fun offWarning(ch: Channel, all: List<Channel>): String {
    val head = if (ch.carrying)
        L10n.s("Этот канал сейчас ведёт трафик. ", "This channel is carrying the traffic now. ")
    else
        L10n.s("Этот канал в резерве: при потере основного он не подхватит трафик. ", "This channel is the backup: it will not take over if the main one is lost. ")
    val next = all.filter { it.dev != ch.dev && !it.paused && !it.absent }.minByOrNull { it.metric }
    val tail = when {
        !ch.carrying -> ""
        next != null -> L10n.s("Трафик уйдёт на «${next.title}». ", "The traffic goes to “${next.title}”. ")
        else -> L10n.s("Других включённых каналов нет — интернет пропадёт. ", "There are no other channels turned on — the internet goes down. ")
    }
    return head + tail + L10n.s(
        "Отключение опускает интерфейс канала и выключает его автозапуск: включится он, только когда вы подключите его сами.",
        "Turning it off brings the channel's interface down and disables its autostart: it comes back only when you turn it on yourself."
    )
}

/** Текст подтверждения «Вести через этот»: какие каналы отключатся и что они сами не вернутся. */
private fun switchWarning(ch: Channel, toOff: List<Channel>): String {
    val head = if (ch.paused)
        L10n.s("Канал подключится и будет вести трафик. ", "The channel is turned on and carries the traffic. ")
    else
        L10n.s("Этот канал будет вести трафик. ", "This channel will carry the traffic. ")
    return head + L10n.s(
        "Каналы выше по приоритету отключаются: ${toOff.joinToString(", ") { "«${it.title}»" }}. ",
        "The higher-priority channels are turned off: ${toOff.joinToString(", ") { "“${it.title}”" }}. "
    ) + L10n.s(
        "Отключение опускает их интерфейсы и выключает автозапуск: они не включатся сами и резервом не станут, пока вы их не подключите. Метрики не меняются.",
        "Turning them off brings their interfaces down and disables their autostart: they do not come back by themselves and are no backup until you turn them on. No metrics are changed."
    )
}

/** Название канала по имени сетевого устройства. */
internal fun devLabel(dev: String): String = when {
    dev.startsWith("wwan") || dev.startsWith("qmi") -> L10n.s("Модем LTE", "LTE modem") + " ($dev)"
    dev.startsWith("usb") -> L10n.s("USB-модем", "USB modem") + " ($dev)"
    dev.startsWith("pppoe") || dev.contains("wan") || dev.startsWith("eth") -> L10n.s("Кабель", "Cable") + " ($dev)"
    else -> dev
}
