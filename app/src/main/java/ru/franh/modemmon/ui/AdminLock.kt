package ru.franh.modemmon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.franh.modemmon.ui.theme.Accent
import ru.franh.modemmon.ui.theme.Muted
import ru.franh.modemmon.ui.theme.Outline
import ru.franh.modemmon.ui.theme.SurfaceHigh
import ru.franh.modemmon.util.L10n

/** Экраны, которым нужны полные права роутера: терминал, файлы, сеть, Wi-Fi, службы. */
val ADMIN_SCREENS = setOf(
    "overview", "log", "procs", "channels", "awg", "wg",
    "system", "term", "cron", "leds", "cpu", "backup", "reboot", "modemcfg",
    "ifaces", "wifi", "nroutes", "clients", "dns", "ping", "wol", "nfw",
    "forkop", "travelmate", "routes", "statusfw"
)

fun needsAdmin(id: String): Boolean =
    id in ADMIN_SCREENS || id.startsWith("ifaceedit:") || id.startsWith("ifacecfg:")

/** Под входом приложения вместо заблокированных слотов нижней панели — экраны модема. */
val APP_MODE_ALIAS = mapOf("overview" to "modem", "clients" to "sms", "system" to "settings")

/**
 * Заглушка вместо раздела администратора, когда открыт только вход приложения:
 * ничего не ломаем и не показываем ошибок — объясняем, как включить.
 */
@Composable
fun AdminLockScreen(onOpenLogin: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            tint = Accent,
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            L10n.s("Раздел для администратора", "Administrator section"),
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            L10n.s(
                "Терминал, файлы, сеть, Wi-Fi, службы и прочее управление роутером работают только в режиме администратора — это полный доступ к роутеру с правами root, который вы включаете сами.\n\n" +
                    "Вход medvemodem-app даёт только модем: сигнал, соты, антенны, SMS, USSD, полосы, подключение и отключение модемов и тест скорости.",
                "The terminal, files, network, Wi-Fi, services and other router management work in administrator mode only — it is full access to the router with root rights, which you enable yourself.\n\n" +
                    "The medvemodem-app login gives the modem only: signal, cells, antennas, SMS, USSD, bands, turning modems on and off, and the speed test."
            ),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = Muted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onOpenLogin,
            colors = ButtonDefaults.buttonColors(containerColor = SurfaceHigh, contentColor = Accent)
        ) {
            Text(L10n.s("Открыть настройки входа", "Open login settings"), fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * Полоса над разделом администратора, когда вход root не может запускать команды:
 * на роутере не установлен пакет modem-telemetry с группой modemmon-admin (полный доступ
 * администратора; приложение само ничего на роутер не ставит).
 */
@Composable
fun MissingRightsBanner() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Outline)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            tint = Accent,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            L10n.s(
                "Права администратора не установлены на роутере — раздел без данных. Установите пакет modem-telemetry для OpenWrt: он даёт входу root группу modemmon-admin — это полный доступ администратора, эквивалент root — и mmterm для терминала.",
                "Administrator rights are not installed on the router — the section has no data. Install the modem-telemetry package for OpenWrt: it grants the root login the modemmon-admin group — full administrator access, the equivalent of root — and mmterm for the terminal."
            ),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = Muted
        )
    }
}
