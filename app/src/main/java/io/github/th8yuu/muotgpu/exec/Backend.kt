package io.github.th8yuu.muotgpu.exec

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

/** Kết quả chạy một lệnh shell. */
data class ExecResult(val code: Int, val out: String, val err: String) {
    val ok: Boolean get() = code == 0

    /** Thành công thật: mã thoát 0 và đầu ra không chứa "Exception". */
    val good: Boolean get() = ok && !out.contains("Exception") && !err.contains("Exception")

    fun text(): String = (out.trim() + "\n" + err.trim()).trim()
}

enum class BackendKind { ROOT, SHIZUKU }

/** Nơi chạy lệnh với quyền shell/root. */
interface Backend {
    val kind: BackendKind

    /** Đang dùng được ngay bây giờ (đã cấp quyền, dịch vụ đang chạy)? */
    suspend fun isReady(): Boolean

    suspend fun exec(command: String): ExecResult
}

/** Đọc stdout/stderr song song và chờ tối đa [timeoutMs]. Chạy trên luồng nền. */
internal fun runProcess(process: Process, timeoutMs: Long): ExecResult {
    var out = ""
    var err = ""
    val t1 = Thread { out = runCatching { process.inputStream.bufferedReader().readText() }.getOrDefault("") }
    val t2 = Thread { err = runCatching { process.errorStream.bufferedReader().readText() }.getOrDefault("") }
    t1.start()
    t2.start()
    val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
    if (!finished) {
        process.destroy()
        t1.join(500)
        t2.join(500)
        return ExecResult(-1, out, "Hết thời gian chờ (${timeoutMs / 1000}s)")
    }
    t1.join(3000)
    t2.join(3000)
    return ExecResult(process.exitValue(), out, err)
}

/** Chạy qua `su -c` (Magisk, KernelSU, APatch...). */
class RootBackend : Backend {
    override val kind = BackendKind.ROOT

    @Volatile
    private var granted = false

    override suspend fun isReady(): Boolean {
        if (granted) return true
        // Lần đầu có thể hiện hộp thoại cấp quyền nên chờ lâu hơn.
        val r = execWith("id -u", 60_000)
        granted = r.ok && r.out.trim() == "0"
        return granted
    }

    override suspend fun exec(command: String): ExecResult = execWith(command, 30_000)

    private suspend fun execWith(command: String, timeoutMs: Long): ExecResult = withContext(Dispatchers.IO) {
        try {
            runProcess(ProcessBuilder("su", "-c", command).start(), timeoutMs)
        } catch (e: Exception) {
            ExecResult(127, "", "Không chạy được su: ${e.message}")
        }
    }
}

/** Chạy qua Shizuku hoặc Shizuku Next (cùng API). */
class ShizukuBackend : Backend {
    override val kind = BackendKind.SHIZUKU

    override suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        ShizukuHelper.running() && ShizukuHelper.permitted()
    }

    override suspend fun exec(command: String): ExecResult = withContext(Dispatchers.IO) {
        try {
            // Shizuku.newProcess là private từ API 13, nên gọi bằng reflection.
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            m.isAccessible = true
            val p = m.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
            runProcess(p, 30_000)
        } catch (e: Throwable) {
            val cause = (e as? java.lang.reflect.InvocationTargetException)?.targetException ?: e
            ExecResult(-1, "", "Shizuku: ${cause.javaClass.simpleName}: ${cause.message}")
        }
    }
}

object ShizukuHelper {
    const val PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 4242

    @Suppress("DEPRECATION")
    fun installed(pm: PackageManager): Boolean =
        runCatching { pm.getPackageInfo(PACKAGE, 0); true }.getOrDefault(false)

    fun running(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun permitted(): Boolean = runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }
}
