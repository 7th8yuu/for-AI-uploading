package io.github.th8yuu.muotgpu.gpu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TweaksTest {

    @Test
    fun parseTreatsNullAndBlankAsEmpty() {
        assertEquals(emptyList<String>(), AngleLists.parse(null))
        assertEquals(emptyList<String>(), AngleLists.parse("null\n"))
        assertEquals(emptyList<String>(), AngleLists.parse("   "))
        assertEquals(listOf("a.b", "c.d"), AngleLists.parse("a.b, c.d\n"))
    }

    @Test
    fun mergeAddsNewAppAndKeepsOthers() {
        val m = AngleLists.merge("com.a.one", "native", "com.b.two", AngleChoice.ANGLE)!!
        assertEquals(listOf("com.a.one", "com.b.two"), m.pkgs)
        assertEquals(listOf("native", "angle"), m.values)
    }

    @Test
    fun mergeReplacesExistingEntry() {
        val m = AngleLists.merge("com.a.one,com.b.two", "angle,native", "com.a.one", AngleChoice.NATIVE)!!
        assertEquals(listOf("com.b.two", "com.a.one"), m.pkgs)
        assertEquals(listOf("native", "native"), m.values)
    }

    @Test
    fun defaultChoiceRemovesEntry() {
        val m = AngleLists.merge("com.a.one,com.b.two", "angle,native", "com.a.one", AngleChoice.DEFAULT)!!
        assertEquals(listOf("com.b.two"), m.pkgs)
        assertEquals(listOf("native"), m.values)
        val empty = AngleLists.merge("com.a.one", "angle", "com.a.one", AngleChoice.DEFAULT)!!
        assertTrue(empty.pkgs.isEmpty())
    }

    @Test
    fun mergeRefusesMismatchedOrUnsafeLists() {
        assertNull(AngleLists.merge("com.a.one,com.b.two", "angle", "com.c.three", AngleChoice.ANGLE))
        assertNull(AngleLists.merge("com.a.one;rm", "angle", "com.c.three", AngleChoice.ANGLE))
    }

    @Test
    fun writeAngleQuotesValuesAndDeletesWhenEmpty() {
        val cmds = Cmds.writeAngle(Merged(listOf("com.a.one", "com.b.two"), listOf("angle", "native")))
        assertEquals("settings put global angle_gl_driver_selection_pkgs 'com.a.one,com.b.two'", cmds[0])
        assertEquals("settings put global angle_gl_driver_selection_values 'angle,native'", cmds[1])
        val del = Cmds.writeAngle(Merged(emptyList(), emptyList()))
        assertTrue(del.all { it.startsWith("settings delete global ") })
    }

    @Test
    fun gameCommands() {
        val pkg = "com.x.game"
        assertEquals(emptyList<String>(), Cmds.gameCommands(pkg, AppTweak()))
        assertEquals(
            listOf("cmd game mode battery com.x.game"),
            Cmds.gameCommands(pkg, AppTweak(gameMode = GameMode.BATTERY)),
        )
        assertEquals(
            listOf("cmd game set --downscale 0.6 --fps 30 com.x.game", "cmd game mode custom com.x.game"),
            Cmds.gameCommands(pkg, AppTweak(gameMode = GameMode.CUSTOM, scale = 0.6, fps = 30)),
        )
        assertEquals(
            listOf("cmd game set --fps 45 com.x.game", "cmd game mode custom com.x.game"),
            Cmds.gameCommands(pkg, AppTweak(gameMode = GameMode.CUSTOM, fps = 45)),
        )
    }

    @Test
    fun customNeedsAtLeastOneSetting() {
        assertNull(AppTweak(gameMode = GameMode.CUSTOM, fps = 30).validate())
        assertTrue(AppTweak(gameMode = GameMode.CUSTOM).validate() != null)
    }

    @Test
    fun packageValidation() {
        assertTrue(Cmds.validPackage("com.android.chrome"))
        assertTrue(Cmds.validPackage("io.github.th8yuu.muotgpu"))
        assertFalse(Cmds.validPackage("com.x; reboot"))
        assertFalse(Cmds.validPackage("nodots"))
        assertFalse(Cmds.validPackage("com.x.game --downscale"))
    }

    @Test
    fun lodParseTreatsEmptyAndNullAsNone() {
        assertEquals(emptyList<String>(), AngleFeatures.parse(""))
        assertEquals(emptyList<String>(), AngleFeatures.parse("null\n"))
        assertEquals(listOf("a", "b"), AngleFeatures.parse("a:b\n"))
    }

    @Test
    fun lodMergeAddsOffsetAndAnisoAfterForeignFlags() {
        assertEquals(
            listOf("forceTextureLodOffset2", "disableAnisotropicFiltering"),
            AngleFeatures.merge("", 2),
        )
        assertEquals(
            listOf("someOtherFeature", "forceTextureLodOffset3", "disableAnisotropicFiltering"),
            AngleFeatures.merge("someOtherFeature:forceTextureLodOffset1", 3),
        )
    }

    @Test
    fun lodMergeDoesNotDuplicateAniso() {
        val m = AngleFeatures.merge("disableAnisotropicFiltering", 1)!!
        assertEquals(1, m.count { it == "disableAnisotropicFiltering" })
        assertEquals(listOf("disableAnisotropicFiltering", "forceTextureLodOffset1"), m)
    }

    @Test
    fun lodRemoveKeepsForeignFlagsAndOnlyDropsAnisoWeSet() {
        assertEquals(
            listOf("someOtherFeature"),
            AngleFeatures.merge("someOtherFeature:forceTextureLodOffset3:disableAnisotropicFiltering", 0),
        )
        // Không có cờ LOD nghĩa là aniso không do ta đặt, giữ nguyên.
        assertEquals(
            listOf("disableAnisotropicFiltering"),
            AngleFeatures.merge("disableAnisotropicFiltering", 0),
        )
        assertEquals(emptyList<String>(), AngleFeatures.merge("", 0))
    }

    @Test
    fun lodMergeRefusesUnsafeOrTooLong() {
        assertNull(AngleFeatures.merge("a;reboot", 1))
        assertNull(AngleFeatures.merge("it's", 1))
        assertNull(AngleFeatures.merge("x".repeat(80), 1))
        // Chỉ khi gỡ thì không dài thêm.
        assertTrue(AngleFeatures.merge("x".repeat(80), 0) != null)
    }

    @Test
    fun setAnglePropQuotesValue() {
        assertEquals(
            "setprop debug.angle.feature_overrides_enabled 'forceTextureLodOffset2:disableAnisotropicFiltering'",
            Cmds.setAngleProp(listOf("forceTextureLodOffset2", "disableAnisotropicFiltering")),
        )
        assertEquals("setprop debug.angle.feature_overrides_enabled ''", Cmds.setAngleProp(emptyList()))
        assertEquals("getprop debug.angle.feature_overrides_enabled", Cmds.GET_ANGLE_PROP)
    }

    @Test
    fun lodNeedsAngleAndValidRange() {
        assertTrue(AppTweak(lod = 2).validate() != null)
        assertTrue(AppTweak(angle = AngleChoice.NATIVE, lod = 1).validate() != null)
        assertNull(AppTweak(angle = AngleChoice.ANGLE, lod = 4).validate())
        assertTrue(AppTweak(angle = AngleChoice.ANGLE, lod = 5).validate() != null)
        assertTrue(AppTweak(angle = AngleChoice.ANGLE, lod = -1).validate() != null)
        assertFalse(AppTweak(angle = AngleChoice.ANGLE, lod = 1).isDefault)
        assertTrue(AppTweak().isDefault)
    }
}
