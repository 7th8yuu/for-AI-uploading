package io.github.th8yuu.muotgpu.gpu

import android.content.Context
import android.content.pm.PackageManager
import io.github.th8yuu.muotgpu.exec.Backend
import io.github.th8yuu.muotgpu.exec.runProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

/** Kết quả kiểm tra máy có thư viện ANGLE hay không. */
data class AngleStatus(
    /** Có cả libEGL_angle.so và libGLESv2_angle.so. */
    val supported: Boolean,
    val foundLibs: List<String>,
    val missingLibs: List<String>,
    /** Giá trị ro.gfx.angle.supported, null nếu không đặt. */
    val propSupported: String?,
    /** Gói APK ANGLE nếu có (com.android.angle / org.chromium.angle). */
    val angleApp: String?,
    val vulkan11: Boolean,
    /** Đã kiểm tra thêm bằng quyền root/Shizuku. */
    val checkedWithPrivilege: Boolean,
) {
    fun detailLines(): List<String> = buildList {
        if (supported) {
            add("Tìm thấy libEGL_angle.so và libGLESv2_angle.so.")
        } else {
            add("Thiếu thư viện: " + missingLibs.joinToString(", "))
        }
        foundLibs.take(4).forEach { add("• $it") }
        add("ro.gfx.angle.supported = " + (propSupported ?: "(không đặt)"))
        add("Gói ANGLE: " + (angleApp ?: "không có"))
        add("Vulkan 1.1+: " + if (vulkan11) "có" else "không (ANGLE trên Android chạy trên Vulkan)")
        if (!checkedWithPrivilege) {
            add("Chưa kiểm tra bằng root/Shizuku nên kết quả có thể chưa đầy đủ.")
        }
        if (supported) {
            add("Lưu ý: ANGLE không đảm bảo nhẹ GPU hơn, hãy thử từng game.")
        }
    }
}

object AngleSupport {
    private const val EGL = "libEGL_angle.so"
    private const val GLES = "libGLESv2_angle.so"

    private val DIRS = listOf(
        "/system/lib64/egl", "/system/lib64",
        "/vendor/lib64/egl", "/vendor/lib64",
        "/system_ext/lib64/egl", "/system_ext/lib64",
        "/product/lib64/egl", "/product/lib64",
        "/system/lib/egl", "/vendor/lib/egl",
    )
    private val PACKAGES = listOf("com.android.angle", "org.chromium.angle")

    suspend fun check(context: Context, backend: Backend?): AngleStatus = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val found = linkedSetOf<String>()

        // 1) Thư mục hệ thống, không cần quyền đặc biệt.
        for (d in DIRS) {
            for (n in listOf(EGL, GLES)) {
                val f = File("$d/$n")
                if (runCatching { f.exists() }.getOrDefault(false)) found += f.path
            }
        }

        // 2) APK ANGLE (thư viện nằm trong lib/ của APK).
        var angleApp: String? = null
        for (p in PACKAGES) {
            @Suppress("DEPRECATION")
            val ai = runCatching { pm.getApplicationInfo(p, 0) }.getOrNull() ?: continue
            if (angleApp == null) angleApp = p
            runCatching {
                ZipFile(ai.sourceDir).use { z ->
                    for (e in java.util.Collections.list(z.entries())) {
                        if (e.name.endsWith("/$EGL") || e.name.endsWith("/$GLES")) found += "$p!/${e.name}"
                    }
                }
            }
        }

        // 3) Kiểm tra lại bằng quyền cao (SELinux có thể che thư mục với app thường).
        var privileged = false
        if (backend != null) {
            val cmd = "for d in ${DIRS.joinToString(" ")}; do ls \$d/$EGL \$d/$GLES 2>/dev/null; done"
            val r = backend.exec(cmd)
            privileged = r.code >= 0 && r.code != 127
            r.out.lines().map { it.trim() }.filter { it.startsWith("/") }.forEach { found += it }
        }

        val hasEgl = found.any { it.endsWith(EGL) }
        val hasGles = found.any { it.endsWith(GLES) }
        val missing = buildList {
            if (!hasEgl) add(EGL)
            if (!hasGles) add(GLES)
        }

        val prop = runCatching {
            runProcess(ProcessBuilder("getprop", "ro.gfx.angle.supported").start(), 3000).out.trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }

        AngleStatus(
            supported = hasEgl && hasGles,
            foundLibs = found.toList(),
            missingLibs = missing,
            propSupported = prop,
            angleApp = angleApp,
            vulkan11 = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x00401000),
            checkedWithPrivilege = privileged,
        )
    }
}
