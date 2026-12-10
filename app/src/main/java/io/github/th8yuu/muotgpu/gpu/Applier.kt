package io.github.th8yuu.muotgpu.gpu

import io.github.th8yuu.muotgpu.exec.Backend
import io.github.th8yuu.muotgpu.exec.ExecResult

/** Áp dụng/gỡ cấu hình cho một app thông qua [backend]. */
class Applier(private val backend: Backend) {

    data class Report(val ok: Boolean, val notes: List<String>, val errors: List<String>)

    /**
     * [prevLod] là mức LOD đã lưu trước đó cho app này, [othersUseLod] là có app khác đang dùng LOD hay không.
     * Hai giá trị này quyết định có được gỡ cờ LOD khỏi thuộc tính dùng chung hay không.
     */
    suspend fun apply(
        pkg: String,
        t: AppTweak,
        angleSupported: Boolean,
        prevLod: Int = 0,
        othersUseLod: Boolean = false,
    ): Report {
        if (!Cmds.validPackage(pkg)) return Report(false, emptyList(), listOf("Tên gói không hợp lệ: $pkg"))
        val notes = mutableListOf<String>()
        val errors = mutableListOf<String>()

        // 1) ANGLE: chỉ bật khi máy có thư viện ANGLE. Đặt về Mặc định (gỡ mục) thì luôn được.
        if (t.angle != AngleChoice.DEFAULT && !angleSupported) {
            errors += "ANGLE: máy không có thư viện ANGLE nên không áp dụng."
        } else {
            applyAngle(pkg, t.angle, notes, errors)
        }

        // 1b) LOD texture (cờ ANGLE trong thuộc tính hệ thống).
        applyLod(t.lod, prevLod, othersUseLod, angleSupported, notes, errors)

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

    /** Gỡ mục ANGLE, gỡ LOD nếu không còn app nào cần, và đặt lại Game Mode của app về cấu hình thiết bị. */
    suspend fun reset(pkg: String, prevLod: Int = 0, othersUseLod: Boolean = false): Report {
        if (!Cmds.validPackage(pkg)) return Report(false, emptyList(), listOf("Tên gói không hợp lệ: $pkg"))
        val notes = mutableListOf<String>()
        val errors = mutableListOf<String>()
        applyAngle(pkg, AngleChoice.DEFAULT, notes, errors)
        applyLod(0, prevLod, othersUseLod, true, notes, errors)
        val c = Cmds.resetGame(pkg)
        val r = backend.exec(c)
        if (r.good) notes += "OK: $c" else errors += "Lệnh lỗi: $c → ${r.text().ifEmpty { "mã ${r.code}" }}"
        return Report(errors.isEmpty(), notes, errors)
    }

    suspend fun forceStop(pkg: String) {
        if (Cmds.validPackage(pkg)) backend.exec(Cmds.forceStop(pkg))
    }

    /**
     * Thuộc tính `debug.angle.feature_overrides_enabled` dùng chung cho mọi app chạy ANGLE, nên:
     * - [lod] > 0: đặt mức này (app đặt sau cùng quyết định mức đang có hiệu lực).
     * - [lod] = 0: chỉ gỡ khi app này từng dùng LOD ([prevLod] > 0) và không app nào khác còn dùng,
     *   để không phá cờ do công cụ khác (ví dụ GameSpace) đặt.
     */
    private suspend fun applyLod(
        lod: Int,
        prevLod: Int,
        othersUseLod: Boolean,
        angleSupported: Boolean,
        notes: MutableList<String>,
        errors: MutableList<String>,
    ) {
        val target = when {
            lod > 0 -> if (angleSupported) lod else return // lỗi thiếu ANGLE đã báo ở bước ANGLE
            prevLod > 0 && !othersUseLod -> 0
            else -> return
        }
        val cur = backend.exec(Cmds.GET_ANGLE_PROP)
        if (!cur.ok) {
            errors += "LOD: không đọc được thuộc tính ${AngleFeatures.PROP} (${failure(cur)})."
            return
        }
        val merged = AngleFeatures.merge(cur.out, target)
        if (merged == null) {
            errors += "LOD: giá trị hiện có của ${AngleFeatures.PROP} chứa ký tự lạ hoặc sẽ quá dài, không sửa để tránh làm hỏng."
            return
        }
        if (merged.toSet() == AngleFeatures.parse(cur.out).toSet()) {
            notes += "LOD: không thay đổi."
            return
        }
        val set = Cmds.setAngleProp(merged)
        val r = backend.exec(set)
        if (!r.good) {
            errors += "Lệnh lỗi: $set → ${r.text().ifEmpty { "mã ${r.code}" }}"
            return
        }
        val check = backend.exec(Cmds.GET_ANGLE_PROP)
        if (AngleFeatures.join(AngleFeatures.parse(check.out)) != AngleFeatures.join(merged)) {
            errors += "LOD: đã ghi nhưng đọc lại không khớp, ROM có thể chặn thuộc tính debug.*."
            return
        }
        notes += if (target > 0) "LOD: đặt mức $target." else "LOD: đã gỡ."
    }

    /** Mã thoát kèm lý do ngắn, để người dùng thấy vì sao lệnh lỗi. */
    private fun failure(r: ExecResult): String {
        val why = r.text().replace('\n', ' ').take(160)
        return if (why.isEmpty()) "mã ${r.code}, không có thông báo" else "mã ${r.code}: $why"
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
            errors += "ANGLE: không đọc được cài đặt hiện tại (${failure(if (!p.ok) p else v)})."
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
