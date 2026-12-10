package io.github.th8yuu.muotgpu

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.th8yuu.muotgpu.data.ConfigStore
import io.github.th8yuu.muotgpu.exec.Backend
import io.github.th8yuu.muotgpu.exec.RootBackend
import io.github.th8yuu.muotgpu.exec.ShizukuBackend
import io.github.th8yuu.muotgpu.exec.ShizukuHelper
import io.github.th8yuu.muotgpu.gpu.Applier
import io.github.th8yuu.muotgpu.gpu.AngleSupport
import io.github.th8yuu.muotgpu.gpu.AngleStatus
import io.github.th8yuu.muotgpu.gpu.AppTweak
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

enum class BackendChoice(val label: String) {
    AUTO("Tự động"),
    ROOT("Root"),
    SHIZUKU("Shizuku"),
}

data class AppItem(val pkg: String, val label: String, val isGame: Boolean)

data class UiState(
    val loading: Boolean = true,
    val apps: List<AppItem> = emptyList(),
    val tweaks: Map<String, AppTweak> = emptyMap(),
    val choice: BackendChoice = BackendChoice.AUTO,
    val checkingRoot: Boolean = false,
    val rootReady: Boolean = false,
    val shizukuInstalled: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuPermitted: Boolean = false,
    val angle: AngleStatus? = null,
    val busy: Boolean = false,
    val message: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ConfigStore(app)
    private val settings = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val root = RootBackend()
    private val shizuku = ShizukuBackend()
    private val refreshLock = Mutex()

    /** Chỉ tự hỏi quyền root một lần mỗi lần mở app, tránh hiện hộp thoại liên tục. */
    private var rootAutoChecked = false

    private val _state = MutableStateFlow(
        UiState(
            tweaks = store.all(),
            choice = BackendChoice.entries.firstOrNull { it.name == settings.getString("backend", null) }
                ?: BackendChoice.AUTO,
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val onBinderReceived = Shizuku.OnBinderReceivedListener { refreshStatus() }
    private val onBinderDead = Shizuku.OnBinderDeadListener { refreshStatus() }
    private val onPermissionResult = Shizuku.OnRequestPermissionResultListener { _, _ -> refreshStatus() }

    init {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(onBinderReceived)
            Shizuku.addBinderDeadListener(onBinderDead)
            Shizuku.addRequestPermissionResultListener(onPermissionResult)
        }
        loadApps()
        refreshStatus()
    }

    override fun onCleared() {
        runCatching {
            Shizuku.removeBinderReceivedListener(onBinderReceived)
            Shizuku.removeBinderDeadListener(onBinderDead)
            Shizuku.removeRequestPermissionResultListener(onPermissionResult)
        }
    }

    private fun activeBackend(): Backend? {
        val s = _state.value
        val shizukuOk = s.shizukuRunning && s.shizukuPermitted
        return when (s.choice) {
            BackendChoice.ROOT -> if (s.rootReady) root else null
            BackendChoice.SHIZUKU -> if (shizukuOk) shizuku else null
            BackendChoice.AUTO -> when {
                shizukuOk -> shizuku
                s.rootReady -> root
                else -> null
            }
        }
    }

    private fun say(msg: String) {
        _state.update { it.copy(message = msg) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun setChoice(c: BackendChoice) {
        settings.edit().putString("backend", c.name).apply()
        _state.update { it.copy(choice = c) }
        refreshStatus(forceRoot = c == BackendChoice.ROOT)
    }

    fun requestShizuku() {
        if (!ShizukuHelper.running()) {
            say("Shizuku chưa chạy. Mở Shizuku hoặc Shizuku Next và khởi động dịch vụ trước.")
        } else {
            ShizukuHelper.requestPermission()
        }
    }

    /** Cập nhật trạng thái root/Shizuku rồi kiểm tra ANGLE. */
    fun refreshStatus(forceRoot: Boolean = false) {
        viewModelScope.launch {
            if (!refreshLock.tryLock()) return@launch
            try {
                val pm = getApplication<Application>().packageManager
                val running = ShizukuHelper.running()
                val permitted = running && ShizukuHelper.permitted()
                val choice = _state.value.choice
                val wantRoot = choice == BackendChoice.ROOT ||
                    (choice == BackendChoice.AUTO && !(running && permitted))
                val needRoot = forceRoot || (wantRoot && !rootAutoChecked)

                var rootOk = _state.value.rootReady
                if (needRoot) {
                    rootAutoChecked = true
                    _state.update { it.copy(checkingRoot = true) }
                    rootOk = root.isReady()
                }
                _state.update {
                    it.copy(
                        shizukuInstalled = ShizukuHelper.installed(pm),
                        shizukuRunning = running,
                        shizukuPermitted = permitted,
                        rootReady = rootOk,
                        checkingRoot = false,
                    )
                }
                val angle = AngleSupport.check(getApplication<Application>(), activeBackend())
                _state.update { it.copy(angle = angle) }
            } finally {
                refreshLock.unlock()
            }
        }
    }

    private fun loadApps() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val list = withContext(Dispatchers.IO) {
                val pm = app.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                @Suppress("DEPRECATION")
                val resolved = pm.queryIntentActivities(intent, 0)
                resolved
                    .mapNotNull { ri ->
                        val ai = ri.activityInfo?.applicationInfo ?: return@mapNotNull null
                        if (ai.packageName == app.packageName) return@mapNotNull null
                        AppItem(ai.packageName, ri.loadLabel(pm).toString(), isGame(ai))
                    }
                    .distinctBy { it.pkg }
                    .sortedBy { it.label.lowercase() }
            }
            _state.update { it.copy(apps = list, loading = false) }
        }
    }

    @Suppress("DEPRECATION")
    private fun isGame(ai: ApplicationInfo): Boolean =
        ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0

    /** Mức LOD đã lưu của [pkg], và có app khác đang dùng LOD hay không (thuộc tính LOD dùng chung). */
    private fun lodContext(pkg: String): Pair<Int, Boolean> {
        val t = _state.value.tweaks
        return (t[pkg]?.lod ?: 0) to t.any { (k, v) -> k != pkg && v.lod > 0 }
    }

    fun apply(item: AppItem, tweak: AppTweak, stopApp: Boolean) {
        tweak.validate()?.let { say(it); return }
        val backend = activeBackend()
        if (backend == null) {
            say("Chưa có quyền root hoặc Shizuku. Xem thẻ Trạng thái để cấp quyền.")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val applier = Applier(backend)
            val (prevLod, othersUseLod) = lodContext(item.pkg)
            val report = applier.apply(
                item.pkg,
                tweak,
                _state.value.angle?.supported == true,
                prevLod,
                othersUseLod,
            )
            if (report.ok) {
                store.save(item.pkg, tweak)
                if (stopApp) applier.forceStop(item.pkg)
            }
            _state.update {
                it.copy(
                    busy = false,
                    tweaks = store.all(),
                    message = if (report.ok) {
                        "Đã áp dụng cho ${item.label}" + if (stopApp) " (đã dừng app)" else ""
                    } else {
                        "[${backend.kind.name.lowercase()}] " + (report.errors.firstOrNull() ?: "Không áp dụng được.")
                    },
                )
            }
        }
    }

    fun reset(item: AppItem) {
        val backend = activeBackend()
        if (backend == null) {
            say("Chưa có quyền root hoặc Shizuku. Xem thẻ Trạng thái để cấp quyền.")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val applier = Applier(backend)
            val (prevLod, othersUseLod) = lodContext(item.pkg)
            val report = applier.reset(item.pkg, prevLod, othersUseLod)
            if (report.ok) {
                store.remove(item.pkg)
                applier.forceStop(item.pkg)
            }
            _state.update {
                it.copy(
                    busy = false,
                    tweaks = store.all(),
                    message = if (report.ok) {
                        "Đã khôi phục mặc định cho ${item.label}"
                    } else {
                        "[${backend.kind.name.lowercase()}] " + (report.errors.firstOrNull() ?: "Không khôi phục được.")
                    },
                )
            }
        }
    }
}
