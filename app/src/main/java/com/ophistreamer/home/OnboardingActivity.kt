package com.ophistreamer.home

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.limelight.PcView
import com.ophistreamer.linkcheck.LinkCheckActivity
import com.ophistreamer.linkcheck.NetProbe
import com.ophistreamer.linkcheck.WifiStatus
import com.ophistreamer.ui.OphiAccent
import com.ophistreamer.ui.OphiBackground
import com.ophistreamer.ui.OphiBorder
import com.ophistreamer.ui.OphiCard
import com.ophistreamer.ui.OphiGood
import com.ophistreamer.ui.OphiMuted
import com.ophistreamer.ui.OphiPill
import com.ophistreamer.ui.OphiPrimaryButton
import com.ophistreamer.ui.OphiSecondaryButton
import com.ophistreamer.ui.OphiText
import com.ophistreamer.ui.OphiToggleRow
import com.ophistreamer.ui.OphiWarn
import com.ophistreamer.ui.focusRing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Pure evaluation of Step 1's live network status (hotspot OR 5 GHz home Wi-Fi) for tests and UI. */
data class OnboardingNetworkState(val ready: Boolean, val label: String, val isWarning: Boolean) {
    companion object {
        fun evaluate(guest: Boolean, hotspotOn: Boolean, wifi: WifiStatus): OnboardingNetworkState = when {
            guest && wifi.connected && wifi.band == "5 GHz" -> OnboardingNetworkState(true, "Connected on 5 GHz Wi-Fi", false)
            guest && wifi.connected && wifi.band == "6 GHz" -> OnboardingNetworkState(true, "Connected on 6 GHz Wi-Fi", false)
            guest && wifi.connected && wifi.band == "2.4 GHz" -> OnboardingNetworkState(true, "On 2.4 GHz Wi-Fi (5 GHz is smoother)", true)
            guest && wifi.connected -> OnboardingNetworkState(true, "Wi-Fi connected", false)
            guest -> OnboardingNetworkState(false, "Join the host phone's 5 GHz hotspot", true)
            hotspotOn -> OnboardingNetworkState(true, "Phone hotspot is on", false)
            wifi.connected && (wifi.band == "5 GHz" || wifi.band == "6 GHz") -> OnboardingNetworkState(true, "Home Wi-Fi (${wifi.band})", false)
            wifi.connected && wifi.band == "2.4 GHz" -> OnboardingNetworkState(true, "Home Wi-Fi (2.4 GHz · switch to 5 GHz)", true)
            wifi.connected -> OnboardingNetworkState(true, "Home Wi-Fi connected", false)
            else -> OnboardingNetworkState(false, "Turn on 5 GHz hotspot or join 5 GHz Wi-Fi", true)
        }
    }
}

/** First-run (and replayable) guided setup: how it works, network, PC & pairing, then calibration + Home tour. */
class OnboardingActivity : ComponentActivity() {
    companion object {
        private const val PREFS = "ophi_home"
        private const val KEY_DONE = "onboarded"
        const val EXTRA_REPLAY = "ophi.onboarding.replay"
        const val PC_APP_URL = "https://github.com/Ophimacus/OphiStreamer/releases/download/windows-latest/OphiStreamerSetup.exe"

        fun isDone(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_DONE, false)
        fun markDone(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DONE, true).apply()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val replay = intent.getBooleanExtra(EXTRA_REPLAY, false)
        setContent {
            OphiBackground {
                Onboarding(
                    replay = replay,
                    onFinish = { runCheck ->
                        markDone(this)
                        if (runCheck) {
                            startActivity(Intent(this, LinkCheckActivity::class.java).putExtra(LinkCheckActivity.EXTRA_AUTOSTART, true))
                        }
                        finish()
                    },
                )
            }
        }
    }
}

@Composable
private fun Onboarding(replay: Boolean, onFinish: (runCheck: Boolean) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var step by remember { mutableIntStateOf(0) }
    var guideOpen by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val next = remember { FocusRequester() }

    // Live status, refreshed automatically every 3 seconds while the wizard is open.
    var hotspotOn by remember { mutableStateOf(false) }
    var wifi by remember { mutableStateOf(WifiStatus(connected = false)) }
    var pcAddress by remember { mutableStateOf<String?>(null) }
    var pcStatus by remember { mutableStateOf<PcStatus?>(null) }
    var paired by remember { mutableStateOf(false) }
    var guest by remember { mutableStateOf(Coop.isGuest(context)) }

    LaunchedEffect(step) {
        while (true) {
            val hs = NetProbe.phoneHotspot(context)
            hotspotOn = hs != null
            wifi = NetProbe.wifiStatus(context)
            if (step == 2) {
                val saved = Recents.savedPcs(context)
                paired = saved.any { it.paired }
                val addr = saved.firstOrNull()?.address
                    ?: pcAddress
                    ?: hs?.let { NetProbe.findSunshineHosts(it).firstOrNull() }
                pcAddress = addr
                pcStatus = addr?.let { withContext(Dispatchers.IO) { PhoneLinkClient.status(it) } }
            }
            delay(3000)
        }
    }
    LaunchedEffect(step, guideOpen) { if (!guideOpen) runCatching { next.requestFocus() } }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("OPHISTREAMER", color = OphiAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "Product guide",
                        color = OphiAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.focusRing().clickable { guideOpen = true }.padding(6.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(4) { i ->
                        Box(Modifier.size(width = 36.dp, height = 4.dp).background(if (i <= step) OphiAccent else OphiBorder))
                    }
                }
                OphiCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when (step) {
                            0 -> {
                                Text("How OphiStreamer works", color = OphiText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "Stream PC games straight to your phone with low lag — no router needed.",
                                    color = OphiMuted, fontSize = 14.sp,
                                )
                                GuideBullet("1. Link on 5 GHz", "Use your phone's 5 GHz Personal Hotspot anywhere, or your home 5 GHz Wi-Fi.")
                                GuideBullet("2. PC runs OphiStreamer + Apollo", "Freezes Windows Wi-Fi lag spikes, handles controller input, and pairs without typing PINs.")
                                GuideBullet("3. Play with controller or touch", "After pairing once, Home gives you one-tap Play, auto-reconnect, and an in-game Quick menu.")
                                OphiToggleRow("Joining another player? (Co-op guest)", guest, "Turn on only for phone 2 in couch co-op") {
                                    guest = it
                                    Coop.setGuest(context, it)
                                }
                            }
                            1 -> {
                                val netState = OnboardingNetworkState.evaluate(guest, hotspotOn, wifi)
                                Text(
                                    if (guest) "Join the host phone's 5 GHz network" else "Pick your 5 GHz link",
                                    color = OphiText, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    if (guest) "Keep your own hotspot off. Join the first phone's 5 GHz hotspot (or the same 5 GHz home Wi-Fi), then pair with the PC."
                                    else "Best anywhere: turn on Personal Hotspot (set AP band to 5 GHz). At home: connect both phone and PC to your 5 GHz Wi-Fi. Status updates automatically.",
                                    color = OphiMuted, fontSize = 14.sp,
                                )
                                OphiPill(
                                    netState.label,
                                    when {
                                        !netState.ready -> OphiWarn
                                        netState.isWarning -> OphiWarn
                                        else -> OphiGood
                                    },
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!guest) {
                                        OphiSecondaryButton("Hotspot settings", Modifier.weight(1f)) { openHotspotSettings(context) }
                                    }
                                    OphiSecondaryButton("Wi-Fi settings", Modifier.weight(1f)) {
                                        context.startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))
                                    }
                                }
                            }
                            2 -> {
                                val pcAppOk = pcStatus != null
                                val apolloOk = pcStatus?.apolloLogin == true
                                Text("Get your Windows PC ready", color = OphiText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "On your PC: install OphiStreamerSetup.exe, create your Apollo login at https://localhost:47990, save it in OphiStreamer Settings, and join this 5 GHz network.",
                                    color = OphiMuted, fontSize = 14.sp,
                                )
                                Text(OnboardingActivity.PC_APP_URL, color = OphiAccent, fontSize = 12.sp)
                                OphiSecondaryButton(if (copied) "Download link copied" else "Copy Windows installer link") {
                                    clipboard.setText(AnnotatedString(OnboardingActivity.PC_APP_URL))
                                    copied = true
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OphiPill(if (pcAddress != null) "PC found" else "Looking for PC", if (pcAddress != null) OphiGood else OphiMuted)
                                    OphiPill(if (pcAppOk) "PC app on" else "PC app off", if (pcAppOk) OphiGood else OphiMuted)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OphiPill(if (apolloOk) "Apollo login saved" else "Save Apollo login", if (apolloOk) OphiGood else OphiWarn)
                                    OphiPill(if (paired) "Paired" else "Not paired", if (paired) OphiGood else OphiWarn)
                                }
                                if (!paired) {
                                    OphiSecondaryButton("Pair my PC") { context.startActivity(Intent(context, PcView::class.java)) }
                                    Text(
                                        when {
                                            guest -> "Pair this phone with the PIN in Apollo's web panel, then enable Allow two phones (co-op) in Windows Settings."
                                            apolloOk -> "Tap your PC in the list. OphiStreamer on Windows will enter the PIN automatically."
                                            else -> "Save your Apollo login in Windows OphiStreamer Settings first for PIN-free pairing, or enter the PIN at https://localhost:47990."
                                        },
                                        color = OphiMuted, fontSize = 12.sp,
                                    )
                                }
                            }
                            else -> {
                                Text("Calibrate & take the Home tour", color = OphiText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    if (replay) "Run a quick 30-second connection check so OphiStreamer picks the best resolution, FPS, and bitrate for this network."
                                    else "Next, a 30-second check measures latency and speed to pick the best settings for your phone — then an interactive tour on Home will point out every control.",
                                    color = OphiMuted, fontSize = 14.sp,
                                )
                            }
                        }
                    }
                }
                OphiPrimaryButton(
                    text = when (step) {
                        0 -> "Start setup"
                        1 -> "Next"
                        2 -> if (paired) "Next" else "Next (pair later)"
                        else -> if (replay) "Run connection check" else "Run check & tour"
                    },
                    focusRequester = next,
                ) {
                    if (step < 3) step++ else onFinish(true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (step > 0) {
                        Text("Back", color = OphiMuted, fontSize = 13.sp, modifier = Modifier.focusRing().clickable { step-- }.padding(6.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (step == 3 && !replay) "Skip check → Home tour" else "Skip setup",
                        color = OphiMuted, fontSize = 13.sp,
                        modifier = Modifier.focusRing().clickable { onFinish(false) }.padding(6.dp),
                    )
                }
            }
        }

        if (guideOpen) {
            ProductGuideSheet(onClose = { guideOpen = false })
        }
    }
}

@Composable
private fun GuideBullet(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = OphiText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(body, color = OphiMuted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

/** Same as Link Check's: the tether action isn't public everywhere, so fall back to wireless settings. */
internal fun openHotspotSettings(context: Context) {
    for (action in listOf("android.settings.TETHER_SETTINGS", android.provider.Settings.ACTION_WIRELESS_SETTINGS)) {
        try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: android.content.ActivityNotFoundException) {
        }
    }
}
