package io.github.th8yuu.muotgpu.gpu

/** Driver GLES dùng cho một app (Settings.Global angle_gl_driver_selection_*). */
enum class AngleChoice(val value: String, val label: String) {
    DEFAULT("default", "Mặc định"),
    ANGLE("angle", "ANGLE"),
    NATIVE("native", "Native"),
}

/** Game Mode của hệ thống (`cmd game`). UNCHANGED = không động vào. */
enum class GameMode(val cmd: String?, val label: String) {
    UNCHANGED(null, "Không đổi"),
    BATTERY("battery", "Tiết kiệm pin"),
    STANDARD("standard", "Chuẩn"),
    PERFORMANCE("performance", "Hiệu năng"),
    CUSTOM("custom", "Tuỳ chỉnh"),
}

/** Các hệ số độ phân giải mà `cmd game set --downscale` chấp nhận. */
val SCALE_OPTIONS: List<Double> =
    listOf(0.9, 0.85, 0.8, 0.75, 0.7, 0.65, 0.6, 0.55, 0.5, 0.45, 0.4, 0.35, 0.3)

val FPS_OPTIONS: List<Int> = listOf(30, 45, 60, 90)

/** Cấu hình tuỳ chỉnh cho một app. [scale] và [fps] chỉ có nghĩa khi [gameMode] là CUSTOM. */
data class AppTweak(
    val angle: AngleChoice = AngleChoice.DEFAULT,
    val gameMode: GameMode = GameMode.UNCHANGED,
    val scale: Double? = null,
    val fps: Int = 0,
) {
    val isDefault: Boolean
        get() = angle == AngleChoice.DEFAULT && gameMode == GameMode.UNCHANGED

    /** Trả về thông báo lỗi nếu cấu hình không hợp lệ, hoặc null. */
    fun validate(): String? =
        if (gameMode == GameMode.CUSTOM && scale == null && fps == 0) {
            "Chế độ Tuỳ chỉnh cần chọn độ phân giải hoặc giới hạn FPS."
        } else {
            null
        }
}

/** Hai danh sách ANGLE (package, driver) sau khi gộp. */
data class Merged(val pkgs: List<String>, val values: List<String>)

/**
 * Hai khoá Settings.Global là danh sách phân tách bằng dấu phẩy, khớp theo vị trí.
 * Hàm ở đây gộp thay đổi cho một package mà KHÔNG làm mất mục của app khác.
 */
object AngleLists {
    private val SAFE = Regex("^[A-Za-z0-9._*-]+$")

    /** `settings get` trả "null" khi chưa đặt. */
    fun parse(raw: String?): List<String> {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty() || s == "null") return emptyList()
        return s.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** Trả null nếu danh sách hiện có lệch độ dài hoặc có ký tự lạ (không an toàn để sửa). */
    fun merge(pkgsRaw: String?, valuesRaw: String?, pkg: String, choice: AngleChoice): Merged? {
        val pkgs = parse(pkgsRaw).toMutableList()
        val values = parse(valuesRaw).toMutableList()
        if (pkgs.size != values.size) return null
        if ((pkgs + values).any { !SAFE.matches(it) }) return null
        while (true) {
            val i = pkgs.indexOf(pkg)
            if (i < 0) break
            pkgs.removeAt(i)
            values.removeAt(i)
        }
        if (choice != AngleChoice.DEFAULT) {
            pkgs.add(pkg)
            values.add(choice.value)
        }
        return Merged(pkgs, values)
    }
}

/** Dựng câu lệnh shell. Chỉ ghép những giá trị đã được kiểm tra. */
object Cmds {
    private val PKG = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    fun validPackage(p: String): Boolean = PKG.matches(p)

    const val GET_PKGS = "settings get global angle_gl_driver_selection_pkgs"
    const val GET_VALUES = "settings get global angle_gl_driver_selection_values"

    fun writeAngle(m: Merged): List<String> =
        if (m.pkgs.isEmpty()) {
            listOf(
                "settings delete global angle_gl_driver_selection_pkgs",
                "settings delete global angle_gl_driver_selection_values",
            )
        } else {
            listOf(
                "settings put global angle_gl_driver_selection_pkgs '${m.pkgs.joinToString(",")}'",
                "settings put global angle_gl_driver_selection_values '${m.values.joinToString(",")}'",
            )
        }

    fun gameCommands(pkg: String, t: AppTweak): List<String> {
        val mode = t.gameMode.cmd ?: return emptyList()
        if (t.gameMode != GameMode.CUSTOM) return listOf("cmd game mode $mode $pkg")
        val set = StringBuilder("cmd game set")
        t.scale?.let { set.append(" --downscale ").append(it.toString()) }
        if (t.fps > 0) set.append(" --fps ").append(t.fps)
        set.append(' ').append(pkg)
        return listOf(set.toString(), "cmd game mode custom $pkg")
    }

    fun resetGame(pkg: String): String = "cmd game reset $pkg"

    fun forceStop(pkg: String): String = "am force-stop $pkg"
}
