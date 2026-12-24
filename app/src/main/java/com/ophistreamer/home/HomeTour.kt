package com.ophistreamer.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ophistreamer.ui.OphiAccent
import com.ophistreamer.ui.OphiBgBottom
import com.ophistreamer.ui.OphiBorder
import com.ophistreamer.ui.OphiCard
import com.ophistreamer.ui.OphiCardShape
import com.ophistreamer.ui.OphiDividerLine
import com.ophistreamer.ui.OphiMuted
import com.ophistreamer.ui.OphiPrimaryButton
import com.ophistreamer.ui.OphiSecondaryButton
import com.ophistreamer.ui.OphiSection
import com.ophistreamer.ui.OphiTabs
import com.ophistreamer.ui.OphiText
import com.ophistreamer.ui.focusRing

const val PRODUCT_GUIDE_URL = "https://github.com/Ophimacus/OphiStreamer/blob/main/GUIDE.md"

/** Anchors on HomeActivity that the interactive spotlight tour highlights. */
object TourTargets {
    const val TOP_BAR = "top_bar"
    const val HERO = "hero"
    const val SHELF = "shelf"
    const val HINTS = "hints"
    const val QUICK_MENU = "quick_menu"
}

/** Ordered stops in the automated Home tour. Pure data so unit tests can verify transitions. */
enum class TourStep(
    val target: String?,
    val title: String,
    val body: String,
    val opensQuickMenu: Boolean = false,
) {
    STATUS_BAR(
        target = TourTargets.TOP_BAR,
        title = "Live status at a glance",
        body = "This bar shows whether your 5 GHz hotspot or Wi-Fi is active, if a controller is connected, and phone temperature and battery.",
    ),
    HERO_PLAY(
        target = TourTargets.HERO,
        title = "One-tap Play and Repair",
        body = "Your paired PC lives here. Tap Play to launch right in. If Apollo ever stalls, Repair restarts it on the PC without leaving the couch.",
    ),
    GAME_SHELF(
        target = TourTargets.SHELF,
        title = "Recent games and Favourites",
        body = "Games you launch appear here for instant resume. Long-press any game card to pin it to Favourites.",
    ),
    SHORTCUT_BAR(
        target = TourTargets.HINTS,
        title = "Connection check and All PCs",
        body = "Press Y (or tap Connection) to run a 30-second speed calibration anytime. Press X (All PCs) to pair a new computer or switch hosts.",
    ),
    QUICK_MENU(
        target = TourTargets.QUICK_MENU,
        title = "Quick menu: Stream, Controls & App",
        body = "Press Start or tap Quick menu to tune resolution/FPS/bitrate, switch touch controls (Auto hides them when a controller plugs in), enable two-phone co-op, or reopen this guide anytime.",
        opensQuickMenu = true,
    ),
    IN_STREAM(
        target = null,
        title = "While you play",
        body = "Inside a game, press Select+Start (or the floating button) for the in-game menu: edit touch buttons live over the game, pick Player 1/2 split-screen crop in co-op, or disconnect while leaving the game running.",
    ),
    ;

    companion object {
        fun next(current: TourStep): TourStep? = entries.getOrNull(current.ordinal + 1)
        fun prev(current: TourStep): TourStep? = entries.getOrNull(current.ordinal - 1)
    }
}

object HomeTourPrefs {
    private const val PREFS = "ophi_home"
    private const val KEY_TOUR_DONE = "home_tour_done"

    fun isTourDone(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_TOUR_DONE, false)

    fun markTourDone(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_TOUR_DONE, true).apply()
    }

    fun resetTour(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_TOUR_DONE, false).apply()
    }

    fun shouldAutoStart(context: Context): Boolean =
        OnboardingActivity.isDone(context) && !isTourDone(context)
}

/** Records a composable's on-screen bounds so [HomeTourOverlay] can spotlight it. */
fun Modifier.tourTarget(key: String, bounds: MutableMap<String, Rect>): Modifier =
    onGloballyPositioned { coords -> bounds[key] = coords.boundsInRoot() }

/**
 * Interactive spotlight overlay over HomeActivity. Dims everything except the active control,
 * draws a glowing accent ring around it, and works with both touch and gamepad (A/Next, B/Skip).
 */
@Composable
fun HomeTourOverlay(
    step: TourStep,
    bounds: Map<String, Rect>,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
) {
    val nextFocus = remember { FocusRequester() }
    LaunchedEffect(step) { runCatching { nextFocus.requestFocus() } }
    val targetRect = step.target?.let { bounds[it] }?.takeIf { !it.isEmpty }
    val density = LocalDensity.current
    val padPx = with(density) { 6.dp.toPx() }
    val radiusPx = with(density) { 10.dp.toPx() }
    val strokePx = with(density) { 2.5.dp.toPx() }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (it.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { onSkip(); true }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_BUTTON_L1 -> { onBack(); true }
                    else -> false
                }
            }
            .clickable(onClick = onNext),
    ) {
        val rootHeightPx = with(density) { maxHeight.toPx() }
        val rootWidthPx = with(density) { maxWidth.toPx() }
        val wide = maxWidth >= 600.dp

        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
        ) {
            drawRect(Color(0xB8000000))
            if (targetRect != null) {
                val left = (targetRect.left - padPx).coerceAtLeast(0f)
                val top = (targetRect.top - padPx).coerceAtLeast(0f)
                val right = (targetRect.right + padPx).coerceAtMost(size.width)
                val bottom = (targetRect.bottom + padPx).coerceAtMost(size.height)
                val boxSize = Size((right - left).coerceAtLeast(0f), (bottom - top).coerceAtLeast(0f))
                val corner = CornerRadius(radiusPx, radiusPx)
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = boxSize,
                    cornerRadius = corner,
                    blendMode = BlendMode.Clear,
                )
                drawRoundRect(
                    color = OphiAccent,
                    topLeft = Offset(left, top),
                    size = boxSize,
                    cornerRadius = corner,
                    style = Stroke(width = strokePx),
                )
            }
        }

        // Place the callout away from the spotlighted area so the user can see what is highlighted.
        val cardAlignment = when {
            step.opensQuickMenu && wide -> Alignment.CenterStart
            targetRect == null -> Alignment.Center
            wide && targetRect.center.x < rootWidthPx * 0.48f -> Alignment.CenterEnd
            wide && targetRect.center.x > rootWidthPx * 0.52f -> Alignment.CenterStart
            targetRect.center.y < rootHeightPx * 0.5f -> Alignment.BottomCenter
            else -> Alignment.TopCenter
        }

        Box(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(18.dp),
            contentAlignment = cardAlignment,
        ) {
            val isLast = TourStep.next(step) == null
            OphiCard(
                Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .border(1.dp, OphiAccent.copy(alpha = 0.7f), OphiCardShape)
                    .clickable(enabled = false) {},
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "TOUR · ${step.ordinal + 1} / ${TourStep.entries.size}",
                            color = OphiAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
                        )
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TourStep.entries.forEach { s ->
                                Box(
                                    Modifier
                                        .size(width = if (s == step) 18.dp else 6.dp, height = 4.dp)
                                        .background(if (s.ordinal <= step.ordinal) OphiAccent else OphiBorder, CircleShape),
                                )
                            }
                        }
                    }
                    Text(step.title, color = OphiText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(step.body, color = OphiMuted, fontSize = 13.sp, lineHeight = 19.sp)
                    Spacer(Modifier.height(2.dp))
                    OphiPrimaryButton(
                        text = if (isLast) "Start playing" else "Next",
                        height = 46.dp,
                        focusRequester = nextFocus,
                        onClick = onNext,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (TourStep.prev(step) != null) {
                            Text(
                                "Back",
                                color = OphiMuted, fontSize = 13.sp,
                                modifier = Modifier.focusRing().clickable(onClick = onBack).padding(6.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            "Skip tour",
                            color = OphiMuted, fontSize = 13.sp,
                            modifier = Modifier.focusRing().clickable(onClick = onSkip).padding(6.dp),
                        )
                    }
                }
            }
        }
    }
}

data class GuideEntry(val title: String, val detail: String)

/** Offline mobile Product Guide content (Setup, Features, Troubleshooting). */
object ProductGuideContent {
    val tabs = listOf("Setup", "Features", "Fixes")

    val setup = listOf(
        GuideEntry(
            "1. Install on your Windows PC",
            "Run OphiStreamerSetup.exe on Windows (one admin prompt). It installs Apollo, ViGEmBus (controller driver), local firewall rules, and Wi-Fi tuning.",
        ),
        GuideEntry(
            "2. Save your Apollo login",
            "Open https://localhost:47990 on your PC once to create a username/password, then save it in OphiStreamer Windows Settings for PIN-free pairing and Repair.",
        ),
        GuideEntry(
            "3. Connect on 5 GHz (Hotspot or Home Wi-Fi)",
            "Direct anywhere: turn on your phone's 5 GHz Personal Hotspot and join it on the PC (click Use current network on PC). At home: connect both devices to your 5 GHz router.",
        ),
        GuideEntry(
            "4. Pair once and calibrate",
            "Tap Pair / All PCs on this phone and select your PC. Then open Connection (Y) to run a 30-second check that picks the best resolution, FPS and bitrate.",
        ),
    )

    val features = listOf(
        GuideEntry(
            "One-tap Play & Auto-resume",
            "After pairing once, tap Play on Home to launch straight in. If Wi-Fi blips mid-game, Auto-resume reconnects you to the same session automatically.",
        ),
        GuideEntry(
            "Smart touch controls & controllers",
            "Plug in a USB-C gamepad (like GameSir) or connect Bluetooth. Touch controls default to Auto: hidden while a controller is plugged in, back if it disconnects. Edit layouts live over any game.",
        ),
        GuideEntry(
            "Two-phone couch co-op & Player views",
            "Pair phone 2 in Apollo and enable Allow two phones in Windows Settings. On phone 2 turn on Quick menu > App > This phone joins another player. In split-screen games, pick Display > Player view (Player 1 / 2) with one-tap Full picture for menus.",
        ),
        GuideEntry(
            "Phone-only PC screen",
            "Enable 'Show the game only on my phone' in Windows Settings to switch the laptop screen off during streaming and restore it automatically when the last phone disconnects.",
        ),
        GuideEntry(
            "Session learning (opt-in)",
            "Enable Quick menu > App > Session learning to watch real frame loss and decoder delay and suggest safer bitrate or FPS steps for the next matching stream.",
        ),
    )

    val fixes = listOf(
        GuideEntry(
            "PC not found or pairing fails",
            "Check both devices are on the same 5 GHz hotspot/Wi-Fi. On Windows, click Repair setup to refresh firewall rules and confirm Apollo login is saved in Settings.",
        ),
        GuideEntry(
            "Stutters or high latency",
            "Switch from 2.4 GHz to 5 GHz, plug the laptop into its charger, and run Connection (Y) to calibrate. On Android, set OphiStreamer battery to Unrestricted and turn off Wi-Fi+ / smart Wi-Fi switching.",
        ),
        GuideEntry(
            "Controller buttons do not respond",
            "On Windows verify Controller driver (ViGEmBus) is Ready (click Repair setup if missing). On Android (especially Honor/MagicOS), turn on OTG for USB-C controllers.",
        ),
        GuideEntry(
            "Stream freezes or Apollo stops answering",
            "Tap Repair on Home (or restart Apollo from Windows). If the laptop screen stayed dark after closing Apollo, press Win+P > PC screen only.",
        ),
    )
}

/**
 * Built-in offline Product Guide sheet, accessible anytime from Quick menu > App or Onboarding.
 */
@Composable
fun ProductGuideSheet(
    onClose: () -> Unit,
    onReplayTour: (() -> Unit)? = null,
    onReplaySetup: (() -> Unit)? = null,
    onOpenConnection: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    val firstTab = remember { FocusRequester() }
    LaunchedEffect(tab) { runCatching { firstTab.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000))
            .safeDrawingPadding()
            .padding(14.dp)
            .onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (it.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_BUTTON_L1 -> { tab = (tab + 2) % 3; true }
                    KeyEvent.KEYCODE_BUTTON_R1 -> { tab = (tab + 1) % 3; true }
                    KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { onClose(); true }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .background(Color(0xFF0E141B), OphiCardShape)
                .border(1.dp, OphiBorder, OphiCardShape),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("OphiStreamer guide", color = OphiText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Works offline · PC + Android", color = OphiMuted, fontSize = 12.sp)
                }
                Box(
                    Modifier.size(40.dp).focusRing(CircleShape).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { Text("✕", color = OphiMuted, fontSize = 16.sp) }
            }

            OphiTabs(ProductGuideContent.tabs, tab, Modifier.padding(horizontal = 8.dp).focusRequester(firstTab)) { tab = it }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val entries = when (tab) {
                    0 -> ProductGuideContent.setup
                    1 -> ProductGuideContent.features
                    else -> ProductGuideContent.fixes
                }
                OphiSection(ProductGuideContent.tabs[tab]) {
                    entries.forEachIndexed { idx, entry ->
                        if (idx > 0) OphiDividerLine()
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.title, color = OphiText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(entry.detail, color = OphiMuted, fontSize = 12.sp, lineHeight = 18.sp)
                        }
                    }
                }

                if (tab == 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onReplayTour != null) {
                            OphiPrimaryButton("Start Home tour", Modifier.weight(1f), height = 44.dp, onClick = onReplayTour)
                        }
                        if (onReplaySetup != null) {
                            OphiSecondaryButton("Setup wizard", Modifier.weight(1f), height = 44.dp, onClick = onReplaySetup)
                        }
                    }
                }
                if (tab == 2 && onOpenConnection != null) {
                    OphiPrimaryButton("Run connection check", height = 44.dp, onClick = onOpenConnection)
                }
                OphiSecondaryButton("Open full online guide", height = 42.dp) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRODUCT_GUIDE_URL)))
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().background(OphiBgBottom).padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("L1 / R1  Tabs", color = OphiMuted, fontSize = 12.sp)
                Text("B  Close", color = OphiMuted, fontSize = 12.sp)
            }
        }
    }
}
