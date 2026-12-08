package io.github.th8yuu.muotgpu.gpu

import io.github.th8yuu.muotgpu.exec.Backend

/** Áp dụng/gỡ cấu hình cho một app thông qua [backend]. */
class Applier(private val backend: Backend) {

    data class Report(val ok: Boolean, val notes: List<String>, val errors: List<String>)

    suspend fun apply(pkg: String, t: AppTweak, angleSupported: Boolean): Report {
        if (!Cmds.validPackage(pkg)) return Report(false, emptyList(), listOf("Tên gói không hợp lệ: $pkg"))
        val notes = mutableListOf<String>()
        val errors = mutableListOf<String>()

        // 1) ANGLE: chỉ bật khi máy có thư viện ANGLE. Đặt về Mặc định (gỡ mục) thì luôn được.
        if (t.angle != AngleChoice.DEFAULT && !angleSupported) {
            errors += "ANGLE: máy không có thư viện ANGLE nên không áp dụng."
        } else {
            applyAngle(pkg, t.angle, notes, errors)
        }

        // 2) Game Mode.
        for (c in Cmds.gameCommands(pkg, t)) {
            val r = backend.exec(c)
            if (r.good) {
                notes += "OK: $c"
            } else {
                errors += "Lệnh lỗi: $c → ${r.text().ifEmpty { "mã ${r.code}" }}"
            }
        }
        return Report(errors.isEmpty(), notes, errors)
    }

    /** Gỡ mục ANGLE và đặt lại Game Mode của app về cấu hình thiết bị. */
    suspend fun reset(pkg: String): Report {
        if (!Cmds.validPackage(pkg)) return Report(false, emptyList(), listOf("Tên gói không hợp lệ: $pkg"))
        val notes = mutableListOf<String>()
        val errors = mutableListOf<String>()
        applyAngle(pkg, AngleChoice.DEFAULT, notes, errors)
        val c = Cmds.resetGame(pkg)
        val r = backend.exec(c)
        if (r.good) notes += "OK: $c" else errors += "Lệnh lỗi: $c → ${r.text().ifEmpty { "mã ${r.code}" }}"
        return Report(errors.isEmpty(), notes, errors)
    }

    suspend fun forceStop(pkg: String) {
        if (Cmds.validPackage(pkg)) backend.exec(Cmds.forceStop(pkg))
    }

    private suspend fun applyAngle(
        pkg: String,
        choice: AngleChoice,
        notes: MutableList<String>,
        errors: MutableList<String>,
    ) {
        val p = backend.exec(Cmds.GET_PKGS)
        val v = backend.exec(Cmds.GET_VALUES)
        if (!p.ok || !v.ok) {
            errors += "ANGLE: không đọc được cài đặt hiện tại."
            return
        }
        val merged = AngleLists.merge(p.out, v.out, pkg, choice)
        if (merged == null) {
            errors += "ANGLE: danh sách hiện có lệch độ dài hoặc có ký tự lạ, không sửa để tránh làm hỏng."
            return
        }
        if (merged.pkgs == AngleLists.parse(p.out) && merged.values == AngleLists.parse(v.out)) {
            notes += "ANGLE: không thay đổi."
            return
        }
        for (c in Cmds.writeAngle(merged)) {
            val r = backend.exec(c)
            if (!r.good) {
                errors += "Lệnh lỗi: $c → ${r.text().ifEmpty { "mã ${r.code}" }}"
                return
            }
        }
        notes += if (choice == AngleChoice.DEFAULT) "ANGLE: đã bỏ cấu hình riêng." else "ANGLE: đặt ${choice.value}."
    }
}
