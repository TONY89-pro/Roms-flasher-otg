package com.rango.flasher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val Bg1 = Color(0xFF0B0A1A)
private val Bg2 = Color(0xFF16112E)
private val Violet = Color(0xFF8B5CF6)
private val Cyan = Color(0xFF22D3EE)
private val Pink = Color(0xFFF472B6)
private val Green = Color(0xFF34D399)
private val Red = Color(0xFFF87171)
private val Amber = Color(0xFFFBBF24)
private val Slate = Color(0xFF94A3B8)

private val LocalBgMode = compositionLocalOf { BgMode.AURORA }

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                MainViewModel.ACTION_USB_PERMISSION -> vm.refresh()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> vm.onDetached()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = IntentFilter().apply {
            addAction(MainViewModel.ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            val barColor = if (vm.bgMode == BgMode.AMOLED) Color.Black else Bg1
            SideEffect {
                window.statusBarColor = barColor.toArgb()
                window.navigationBarColor = barColor.toArgb()
            }
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Violet,
                    background = Bg1,
                    surface = Bg1,
                    onSurface = Color.White,
                )
            ) {
                RangoApp(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.refresh()
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        super.onDestroy()
    }
}

@Composable
private fun Modifier.glass(radius: Dp = 20.dp, borderColors: List<Color>? = null): Modifier {
    val amoled = LocalBgMode.current == BgMode.AMOLED
    val bc = borderColors ?: listOf(Color(if (amoled) 0x33FFFFFF else 0x55FFFFFF), Color(0x11FFFFFF))
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(if (amoled) Color(0xFF0A0A0A) else Color(0x14FFFFFF))
        .border(1.dp, Brush.linearGradient(bc), shape)
}

private fun infoLabel(k: String): String = when (k) {
    "product" -> L.t("Producto", "Product")
    "variant" -> L.t("Variante", "Variant")
    "current-slot" -> L.t("Slot actual", "Current slot")
    "unlocked" -> L.t("Bootloader desbloqueado", "Bootloader unlocked")
    "is-userspace" -> "Fastbootd"
    "max-download-size" -> L.t("Descarga máxima", "Max download")
    else -> k
}

@Composable
fun RangoApp(vm: MainViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.pickFile(uri)
    }
    val haptic = LocalHapticFeedback.current
    var confirm by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val amoled = vm.bgMode == BgMode.AMOLED

    CompositionLocalProvider(LocalBgMode provides vm.bgMode) {
        Surface(Modifier.fillMaxSize(), color = Color.Transparent) {
            Box(Modifier.fillMaxSize()) {
                AppBackground(vm.bgMode)
                if (showSettings) {
                    SettingsScreen(vm) { showSettings = false }
                } else {
                    AnimatedVisibility(
                        visible = started,
                        enter = fadeIn(tween(700)) + slideInVertically(tween(700)) { it / 10 }
                    ) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Header { showSettings = true }
                            StatusCard(vm)
                            FileCard(vm) { picker.launch(arrayOf("*/*")) }
                            PartitionSection(vm) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            ProgressSection(vm)
                            FlashButton(enabled = vm.canFlash) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                confirm = true
                            }
                            ActionsRow(vm)
                            TerminalCard(vm)
                        }
                    }
                }
            }
        }

        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                containerColor = if (amoled) Color(0xFF0A0A0A) else Color(0xFF1A1533),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = { Text(L.t("¿Flashear?", "Flash?"), fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        L.t(
                            "Vas a escribir «${vm.fileName}» en la partición «${vm.partition}». Un archivo equivocado puede dejar el teléfono sin arrancar.",
                            "You are about to write “${vm.fileName}” to the “${vm.partition}” partition. The wrong file can leave the phone unable to boot."
                        )
                    )
                },
                confirmButton = {
                    TextButton(onClick = { confirm = false; vm.flash() }) {
                        Text(L.t("⚡ Flashear", "⚡ Flash"), color = Cyan, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirm = false }) { Text(L.t("Cancelar", "Cancel"), color = Slate) }
                }
            )
        }
    }
}

@Composable
private fun AppBackground(mode: BgMode) {
    when (mode) {
        BgMode.AMOLED -> Box(Modifier.fillMaxSize().background(Color.Black))
        BgMode.DARK -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Bg1, Bg2))))
        BgMode.AURORA -> AnimatedBackground()
    }
}

@Composable
private fun AnimatedBackground() {
    val t = rememberInfiniteTransition(label = "bg")
    val a by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "a"
    )
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Bg1, Bg2)))
        val r1 = size.width * 0.9f
        val c1 = Offset(size.width * (0.1f + 0.7f * a), size.height * 0.12f)
        drawCircle(
            Brush.radialGradient(listOf(Violet.copy(alpha = 0.40f), Color.Transparent), c1, r1),
            radius = r1, center = c1
        )
        val r2 = size.width * 0.8f
        val c2 = Offset(size.width * (0.9f - 0.7f * a), size.height * 0.85f)
        drawCircle(
            Brush.radialGradient(listOf(Cyan.copy(alpha = 0.28f), Color.Transparent), c2, r2),
            radius = r2, center = c2
        )
        val r3 = size.width * 0.6f
        val c3 = Offset(size.width * 0.5f, size.height * (0.45f + 0.15f * a))
        drawCircle(
            Brush.radialGradient(listOf(Pink.copy(alpha = 0.15f), Color.Transparent), c3, r3),
            radius = r3, center = c3
        )
    }
}

@Composable
private fun Header(onSettings: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "Rango Flasher",
                style = TextStyle(
                    brush = Brush.linearGradient(listOf(Cyan, Violet, Pink)),
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            )
            Text(
                L.t("fastboot por cable OTG", "fastboot over OTG cable"),
                color = Slate, fontSize = 13.sp, letterSpacing = 1.sp
            )
        }
        Box(
            Modifier.size(44.dp).glass(50.dp).clickable(onClick = onSettings),
            contentAlignment = Alignment.Center
        ) { Text("⚙️", fontSize = 20.sp) }
    }
}

@Composable
private fun PulseOrb(color: Color) {
    val t = rememberInfiniteTransition(label = "orb")
    val s by t.animateFloat(
        1f, 2.4f,
        infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "s"
    )
    val al by t.animateFloat(
        0.55f, 0f,
        infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "al"
    )
    Canvas(Modifier.size(30.dp)) {
        val base = size.minDimension * 0.22f
        drawCircle(color.copy(alpha = al), radius = base * s)
        drawCircle(color, radius = base)
    }
}

@Composable
private fun StatusCard(vm: MainViewModel) {
    val orb = when {
        vm.busy -> Amber
        vm.connected -> Green
        else -> Slate
    }
    val border = if (vm.connected) listOf(Green.copy(alpha = 0.8f), Cyan.copy(alpha = 0.25f)) else null
    Column(Modifier.fillMaxWidth().glass(borderColors = border).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulseOrb(orb)
            Spacer(Modifier.width(6.dp))
            Text(
                vm.status,
                color = if (vm.connected) Green else Color(0xFFE2E8F0),
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f)
            )
        }
        AnimatedVisibility(vm.info.isNotEmpty()) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                vm.info.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth()) {
                        pair.forEach { (k, v) ->
                            Column(Modifier.weight(1f)) {
                                Text(infoLabel(k), color = Slate, fontSize = 11.sp)
                                Text(v, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun FileCard(vm: MainViewModel, onClick: () -> Unit) {
    val has = vm.fileName != null
    Row(
        Modifier
            .fillMaxWidth()
            .glass(borderColors = if (has) listOf(Violet, Cyan.copy(alpha = 0.3f)) else null)
            .clickable(enabled = !vm.busy, onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Violet, Cyan))),
            contentAlignment = Alignment.Center
        ) { Text(if (has) "✓" else "📦", fontSize = 22.sp, color = Color.White) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                vm.fileName ?: L.t("Elegir archivo .img", "Choose .img file"),
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                if (has) "${vm.fileSize / 1_048_576} MB · " + L.t("toca para cambiar", "tap to change")
                else L.t("Toca para buscarlo en tu teléfono", "Tap to browse your phone"),
                color = Slate, fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun PartChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Violet else Color(0x22FFFFFF), label = "chip")
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(
            text,
            color = if (selected) Color.White else Color(0xFFCBD5E1),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun PartitionSection(vm: MainViewModel, onTick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = vm.partition,
            onValueChange = { vm.partition = it },
            label = { Text(L.t("Partición", "Partition")) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = Cyan,
                focusedBorderColor = Violet,
                unfocusedBorderColor = Color(0x33FFFFFF),
                focusedLabelColor = Violet,
                unfocusedLabelColor = Slate,
            )
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("boot", "init_boot", "vendor_boot", "dtbo", "recovery", "vbmeta").forEach {
                PartChip(it, vm.partition.trim() == it) { vm.partition = it; onTick() }
            }
        }
    }
}

@Composable
private fun ProgressSection(vm: MainViewModel) {
    val p = vm.progress
    AnimatedVisibility(visible = p != null || vm.busy) {
        val anim by animateFloatAsState(p ?: 0f, tween(300), label = "p")
        val t = rememberInfiniteTransition(label = "busy")
        val pulse by t.animateFloat(
            0.4f, 1f,
            infiniteRepeatable(tween(800), RepeatMode.Reverse),
            label = "pulse"
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(
                    if (p != null) L.t("Enviando al teléfono…", "Sending to phone…") else L.t("⏳ Trabajando…", "⏳ Working…"),
                    color = Color(0xFFE2E8F0), fontSize = 13.sp,
                    modifier = Modifier.weight(1f).alpha(if (p != null) 1f else pulse)
                )
                if (p != null) Text("${(anim * 100).toInt()}%", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(Color(0x22FFFFFF))) {
                Box(
                    Modifier
                        .fillMaxWidth(if (p != null) anim.coerceIn(0f, 1f) else pulse)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(Cyan, Violet, Pink)))
                )
            }
        }
    }
}

@Composable
private fun FlashButton(enabled: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.96f else 1f, label = "press")
    val t = rememberInfiniteTransition(label = "btn")
    val shift by t.animateFloat(
        0f, 900f,
        infiniteRepeatable(tween(3500, easing = LinearEasing), RepeatMode.Restart),
        label = "shift"
    )
    val brush = if (enabled) Brush.linearGradient(
        listOf(Violet, Cyan, Pink, Violet),
        start = Offset(shift, 0f), end = Offset(shift + 900f, 0f), tileMode = TileMode.Repeated
    ) else Brush.horizontalGradient(listOf(Color(0xFF2A2840), Color(0xFF2A2840)))
    Box(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .scale(sc)
            .clip(RoundedCornerShape(20.dp))
            .background(brush)
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (enabled) "⚡  " + L.t("Flashear", "Flash") else L.t("Flashear", "Flash"),
            color = if (enabled) Color.White else Color(0xFF6B7280),
            fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp
        )
    }
}

@Composable
private fun GlassPill(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .alpha(if (enabled) 1f else 0.4f)
            .glass(50.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp)
    ) {
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ActionsRow(vm: MainViewModel) {
    val on = vm.connected && !vm.busy
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            L.t("REINICIAR / HERRAMIENTAS", "REBOOT / TOOLS"),
            color = Slate, fontSize = 11.sp, letterSpacing = 1.5.sp
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassPill("🔄 " + L.t("Sistema", "System"), on) { vm.reboot("reboot") }
            GlassPill("⚙️ Bootloader", on) { vm.reboot("reboot-bootloader") }
            GlassPill("🛠️ Recovery", on) { vm.reboot("reboot-recovery") }
            GlassPill("⚡ Fastbootd", on) { vm.reboot("reboot-fastboot") }
            GlassPill("📋 getvar all", on) { vm.getAll() }
        }
    }
}

@Composable
private fun TerminalCard(vm: MainViewModel) {
    val amoled = LocalBgMode.current == BgMode.AMOLED
    val listState = rememberLazyListState()
    LaunchedEffect(vm.log.size) {
        if (vm.log.isNotEmpty()) listState.animateScrollToItem(vm.log.size - 1)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (amoled) Color.Black else Color(0xCC05050F))
            .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(20.dp))
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(Red, Amber, Green).forEach {
                Box(Modifier.size(9.dp).clip(CircleShape).background(it))
                Spacer(Modifier.width(6.dp))
            }
            Spacer(Modifier.width(4.dp))
            Text(L.t("registro", "log"), color = Slate, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
        Box(Modifier.height(240.dp).padding(horizontal = 14.dp).padding(bottom = 12.dp)) {
            if (vm.log.isEmpty()) {
                Text(
                    L.t("$ esperando acciones…", "$ waiting for actions…"),
                    color = Color(0xFF475569), fontFamily = FontFamily.Monospace, fontSize = 12.sp
                )
            }
            LazyColumn(state = listState) {
                items(vm.log) { line ->
                    val c = when {
                        line.startsWith("✔") -> Green
                        line.startsWith("✖") -> Red
                        line.startsWith("▶") -> Cyan
                        else -> Color(0xFFCBD5E1)
                    }
                    Text(line, color = c, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                }
            }
        }
    }
}

// ───────────────────────── Ajustes / Settings ─────────────────────────

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Slate, fontSize = 11.sp, letterSpacing = 1.5.sp)
}

@Composable
private fun OptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    preview: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .glass(borderColors = if (selected) listOf(Violet, Cyan) else null)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        preview()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (subtitle.isNotEmpty()) Text(subtitle, color = Slate, fontSize = 12.sp)
        }
        if (selected) Text("✓", color = Green, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
    }
}

@Composable
private fun Swatch(brush: Brush) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(brush)
            .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(12.dp))
    )
}

@Composable
private fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).glass(50.dp).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) { Text("←", color = Color.White, fontSize = 20.sp) }
            Spacer(Modifier.width(14.dp))
            Text(
                L.t("Ajustes", "Settings"),
                style = TextStyle(
                    brush = Brush.linearGradient(listOf(Cyan, Violet, Pink)),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            )
        }

        SectionTitle(L.t("IDIOMA", "LANGUAGE"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OptionCard("Español", "", !L.en, Modifier.weight(1f), preview = { LangBadge("ES") }) { vm.setEnglish(false) }
            OptionCard("English", "", L.en, Modifier.weight(1f), preview = { LangBadge("EN") }) { vm.setEnglish(true) }
        }

        SectionTitle(L.t("FONDO", "BACKGROUND"))
        OptionCard(
            "Aurora", L.t("Luces animadas de colores", "Animated colored lights"),
            vm.bgMode == BgMode.AURORA, Modifier.fillMaxWidth(),
            preview = { Swatch(Brush.linearGradient(listOf(Violet, Cyan, Pink))) }
        ) { vm.setBg(BgMode.AURORA) }
        OptionCard(
            L.t("Oscuro", "Dark"), L.t("Degradado nocturno, sin animación", "Night gradient, no animation"),
            vm.bgMode == BgMode.DARK, Modifier.fillMaxWidth(),
            preview = { Swatch(Brush.verticalGradient(listOf(Bg1, Bg2))) }
        ) { vm.setBg(BgMode.DARK) }
        OptionCard(
            "AMOLED", L.t("Negro puro: ahorra batería en pantallas AMOLED", "Pure black: saves battery on AMOLED screens"),
            vm.bgMode == BgMode.AMOLED, Modifier.fillMaxWidth(),
            preview = { Swatch(Brush.verticalGradient(listOf(Color.Black, Color.Black))) }
        ) { vm.setBg(BgMode.AMOLED) }

        Spacer(Modifier.height(6.dp))
        Text("Rango Flasher · v1.0", color = Color(0xFF475569), fontSize = 12.sp)
    }
}

@Composable
private fun LangBadge(code: String) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(Violet, Cyan))),
        contentAlignment = Alignment.Center
    ) { Text(code, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp) }
}
