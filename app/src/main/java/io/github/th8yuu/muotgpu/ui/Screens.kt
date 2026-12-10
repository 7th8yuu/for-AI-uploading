package io.github.th8yuu.muotgpu.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.th8yuu.muotgpu.AppItem
import io.github.th8yuu.muotgpu.BackendChoice
import io.github.th8yuu.muotgpu.MainViewModel
import io.github.th8yuu.muotgpu.UiState
import io.github.th8yuu.muotgpu.gpu.AngleChoice
import io.github.th8yuu.muotgpu.gpu.AngleStatus
import io.github.th8yuu.muotgpu.gpu.AppTweak
import io.github.th8yuu.muotgpu.gpu.FPS_OPTIONS
import io.github.th8yuu.muotgpu.gpu.GameMode
import io.github.th8yuu.muotgpu.gpu.LOD_MAX
import io.github.th8yuu.muotgpu.gpu.SCALE_OPTIONS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class Filter(val label: String) {
    ALL("Tất cả"),
    GAMES("Game"),
    TUNED("Đã chỉnh"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(Filter.ALL) }
    var selected by remember { mutableStateOf<AppItem?>(null) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        val m = state.message
        if (m != null) {
            snackbar.showSnackbar(m)
            vm.consumeMessage()
        }
    }

    val shown = remember(state.apps, state.tweaks, query, filter) {
        state.apps.filter { a ->
            val matchesQuery = query.isBlank() ||
                a.label.contains(query, ignoreCase = true) ||
                a.pkg.contains(query, ignoreCase = true)
            val matchesFilter = when (filter) {
                Filter.ALL -> true
                Filter.GAMES -> a.isGame
                Filter.TUNED -> state.tweaks.containsKey(a.pkg)
            }
            matchesQuery && matchesFilter
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Mượt GPU") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { BackendCard(state, vm) }
            item { AngleCard(state.angle) }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Tìm app hoặc game") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                )
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Filter.entries.forEach { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(f.label) },
                        )
                    }
                }
            }
            if (state.loading) {
                item { CircularProgressIndicator() }
            }
            items(shown, key = { it.pkg }) { app ->
                AppRow(app, state.tweaks[app.pkg]) { selected = app }
            }
        }
    }

    selected?.let { app ->
        TweakSheet(app, state, vm) { selected = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackendCard(state: UiState, vm: MainViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Trạng thái", style = MaterialTheme.typography.titleMedium)
            Text(
                "Root: " + when {
                    state.checkingRoot -> "đang kiểm tra…"
                    state.rootReady -> "sẵn sàng"
                    else -> "chưa có hoặc chưa cấp quyền"
                },
            )
            Text(
                "Shizuku / Shizuku Next: " + when {
                    state.shizukuPermitted -> "sẵn sàng"
                    state.shizukuRunning -> "đang chạy, chưa cấp quyền"
                    state.shizukuInstalled -> "đã cài nhưng chưa chạy"
                    else -> "chưa cài hoặc chưa chạy"
                },
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                BackendChoice.entries.forEachIndexed { i, c ->
                    SegmentedButton(
                        selected = state.choice == c,
                        onClick = { vm.setChoice(c) },
                        shape = SegmentedButtonDefaults.itemShape(i, BackendChoice.entries.size),
                    ) { Text(c.label) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.refreshStatus(forceRoot = true) }) { Text("Kiểm tra lại") }
                if (state.shizukuRunning && !state.shizukuPermitted) {
                    Button(onClick = { vm.requestShizuku() }) { Text("Cấp quyền Shizuku") }
                }
            }
        }
    }
}

@Composable
private fun AngleCard(a: AngleStatus?) {
    val ok = a?.supported == true
    val container = when {
        a == null -> MaterialTheme.colorScheme.surfaceVariant
        ok -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Warning, contentDescription = null)
                Text(
                    when {
                        a == null -> "ANGLE: đang kiểm tra…"
                        ok -> "ANGLE: Hỗ trợ"
                        else -> "ANGLE: Không hỗ trợ"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            a?.detailLines()?.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun AppRow(app: AppItem, tweak: AppTweak?, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(summary(app, tweak), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = { AppIcon(app.pkg) },
    )
}

private fun summary(app: AppItem, t: AppTweak?): String {
    if (t == null) return app.pkg
    val parts = mutableListOf<String>()
    if (t.angle != AngleChoice.DEFAULT) parts += t.angle.label
    if (t.lod > 0) parts += "LOD ${t.lod}"
    if (t.gameMode != GameMode.UNCHANGED) parts += t.gameMode.label
    t.scale?.let { parts += "${(it * 100).roundToInt()}%" }
    if (t.fps > 0) parts += "${t.fps} FPS"
    return if (parts.isEmpty()) app.pkg else parts.joinToString(" · ")
}

@Composable
private fun AppIcon(pkg: String) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
        }
    }
    val b = bmp
    if (b != null) {
        Image(b, contentDescription = null, modifier = Modifier.size(40.dp))
    } else {
        Spacer(Modifier.size(40.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TweakSheet(app: AppItem, state: UiState, vm: MainViewModel, onDismiss: () -> Unit) {
    val current = state.tweaks[app.pkg] ?: AppTweak()
    var angle by remember(app.pkg) { mutableStateOf(current.angle) }
    var lod by remember(app.pkg) { mutableStateOf(current.lod) }
    var mode by remember(app.pkg) { mutableStateOf(current.gameMode) }
    var scale by remember(app.pkg) { mutableStateOf<Double?>(current.scale) }
    var fps by remember(app.pkg) { mutableStateOf(current.fps) }
    var stopApp by remember { mutableStateOf(true) }
    val angleOk = state.angle?.supported == true

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(app.label, style = MaterialTheme.typography.headlineSmall)
            Text(app.pkg, style = MaterialTheme.typography.bodySmall)

            Text("Driver đồ hoạ (ANGLE)", style = MaterialTheme.typography.titleSmall)
            if (!angleOk) {
                Text(
                    if (state.angle == null) {
                        "Đang kiểm tra thư viện ANGLE…"
                    } else {
                        "Máy này không có thư viện ANGLE nên không bật được. Xem thẻ ANGLE ở màn hình chính."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                AngleChoice.entries.forEachIndexed { i, c ->
                    SegmentedButton(
                        selected = angle == c,
                        onClick = {
                            angle = c
                            if (c != AngleChoice.ANGLE) lod = 0
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, AngleChoice.entries.size),
                        enabled = angleOk || c == AngleChoice.DEFAULT,
                    ) { Text(c.label) }
                }
            }

            Text("LOD texture (ANGLE)", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = lod == 0, onClick = { lod = 0 }, label = { Text("Tắt") })
                (1..LOD_MAX).forEach { n ->
                    FilterChip(
                        selected = lod == n,
                        onClick = {
                            lod = n
                            angle = AngleChoice.ANGLE
                        },
                        enabled = angleOk,
                        label = { Text("Mức $n") },
                    )
                }
            }
            Text(
                "Giảm độ nét texture của cả game, nhân vật cũng mờ theo. Mức càng cao càng mờ, đổi lại nhẹ GPU hơn. " +
                    "Chọn mức sẽ tự bật ANGLE cho game này. Cờ này là thuộc tính hệ thống dùng chung cho mọi app chạy ANGLE " +
                    "và mất sau khi khởi động lại: mở app và bấm Áp dụng lại. Tính năng thử nghiệm.",
                style = MaterialTheme.typography.bodySmall,
            )

            Text("Game mode", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GameMode.entries.forEach { m ->
                    FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.label) })
                }
            }

            if (mode == GameMode.CUSTOM) {
                Text("Độ phân giải render", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = scale == null, onClick = { scale = null }, label = { Text("Mặc định") })
                    SCALE_OPTIONS.forEach { s ->
                        FilterChip(
                            selected = scale == s,
                            onClick = { scale = s },
                            label = { Text("${(s * 100).roundToInt()}%") },
                        )
                    }
                }
                Text("Giới hạn FPS", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = fps == 0, onClick = { fps = 0 }, label = { Text("Mặc định") })
                    FPS_OPTIONS.forEach { f ->
                        FilterChip(selected = fps == f, onClick = { fps = f }, label = { Text("$f") })
                    }
                }
            }

            Text(
                "Hệ thống không phân biệt được nhân vật với nền, nên cả LOD lẫn giảm độ phân giải render " +
                    "đều làm mờ cả game. Muốn chỉ giảm chi tiết nền thì chỉnh trong cài đặt đồ hoạ của chính game.",
                style = MaterialTheme.typography.bodySmall,
            )

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = stopApp, onCheckedChange = { stopApp = it })
                Text("Dừng app sau khi áp dụng (để có hiệu lực)")
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        vm.reset(app)
                        onDismiss()
                    },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f),
                ) { Text("Khôi phục") }
                Button(
                    onClick = {
                        val isCustom = mode == GameMode.CUSTOM
                        vm.apply(
                            app,
                            AppTweak(
                                angle = angle,
                                lod = lod,
                                gameMode = mode,
                                scale = if (isCustom) scale else null,
                                fps = if (isCustom) fps else 0,
                            ),
                            stopApp,
                        )
                        onDismiss()
                    },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f),
                ) { Text("Áp dụng") }
            }
        }
    }
}
