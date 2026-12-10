package io.github.th8yuu.muotgpu.data

import android.content.Context
import io.github.th8yuu.muotgpu.gpu.AngleChoice
import io.github.th8yuu.muotgpu.gpu.AppTweak
import io.github.th8yuu.muotgpu.gpu.GameMode
import io.github.th8yuu.muotgpu.gpu.LOD_MAX
import org.json.JSONObject

/** Lưu cấu hình từng app trong SharedPreferences (mỗi package một chuỗi JSON). */
class ConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("tweaks", Context.MODE_PRIVATE)

    fun all(): Map<String, AppTweak> {
        val map = LinkedHashMap<String, AppTweak>()
        for ((k, v) in prefs.all) {
            val s = v as? String ?: continue
            decode(s)?.let { map[k] = it }
        }
        return map
    }

    fun save(pkg: String, t: AppTweak) {
        if (t.isDefault) {
            prefs.edit().remove(pkg).apply()
        } else {
            prefs.edit().putString(pkg, encode(t)).apply()
        }
    }

    fun remove(pkg: String) {
        prefs.edit().remove(pkg).apply()
    }

    private fun encode(t: AppTweak): String {
        val o = JSONObject()
        o.put("angle", t.angle.name)
        o.put("mode", t.gameMode.name)
        val sc = t.scale
        if (sc != null) o.put("scale", sc)
        o.put("fps", t.fps)
        o.put("lod", t.lod)
        return o.toString()
    }

    private fun decode(s: String): AppTweak? = runCatching {
        val o = JSONObject(s)
        AppTweak(
            angle = AngleChoice.entries.firstOrNull { it.name == o.optString("angle") } ?: AngleChoice.DEFAULT,
            gameMode = GameMode.entries.firstOrNull { it.name == o.optString("mode") } ?: GameMode.UNCHANGED,
            scale = if (o.has("scale")) o.getDouble("scale") else null,
            fps = o.optInt("fps", 0),
            lod = o.optInt("lod", 0).coerceIn(0, LOD_MAX),
        )
    }.getOrNull()
}
