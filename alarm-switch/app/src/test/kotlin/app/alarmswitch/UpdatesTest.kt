package app.alarmswitch

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.Intent
import android.content.pm.PackageInfo
import android.os.Process
import app.alarmswitch.update.Progress
import app.alarmswitch.update.Release
import app.alarmswitch.update.Updates
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** New versions find their way onto the phone, but never at the cost of an alarm. */
@RunWith(RobolectricTestRunner::class)
class UpdatesTest {
    @get:Rule val night = Night(june(7, 21, 10))
    @get:Rule val website = TemporaryFolder()

    private val newer = Release(BuildConfig.VERSION_CODE + 1L, "9.9", "Rings louder.")
    private val updates by lazy { Updates(night.app, website.root.toURI().toString()) }
    private val packages get() = shadowOf(night.app.packageManager)

    @Before
    fun prepare() {
        night.with(MORNING)
        packages.setCanRequestPackageInstalls(true)
        onScreen(false)
    }

    private fun publish(release: Release) {
        website.root.resolve("latest.json")
            .writeText("""{"code": ${release.code}, "name": "${release.name}", "notes": "${release.notes}"}""")
        website.root.resolve("alarm-switch.apk").writeText("version ${release.code}")
        for (name in listOf("update.part", "update-${release.code}.apk")) {
            packages.setPackageArchiveInfo(
                File(night.app.cacheDir, name).path,
                PackageInfo().apply {
                    packageName = night.app.packageName
                    longVersionCode = release.code
                },
            )
        }
    }

    private fun onScreen(visible: Boolean) = shadowOf(night.app.getSystemService(ActivityManager::class.java)).setProcesses(
        listOf(
            RunningAppProcessInfo().apply {
                pid = Process.myPid()
                importance = if (visible) RunningAppProcessInfo.IMPORTANCE_FOREGROUND else RunningAppProcessInfo.IMPORTANCE_SERVICE
            },
        ),
    )

    private fun run(): Progress = runBlocking {
        updates.run()
        updates.progress.value
    }

    @Test
    fun `nothing newer`() {
        publish(newer.copy(code = BuildConfig.VERSION_CODE.toLong()))
        assertEquals(Progress.UpToDate(june(7, 21, 10)), run())
    }

    @Test
    fun `a newer version installs itself in a quiet hour`() {
        publish(newer)
        assertEquals(Progress.Installing(newer), run())
        assertEquals(1, night.app.packageManager.packageInstaller.mySessions.size)
    }

    @Test
    fun `it waits while an alarm is near`() {
        publish(newer)
        night.at(june(8, 5, 20))
        assertEquals(Progress.Ready(newer), run())
        night.at(june(8, 7, 30))
        assertEquals(Progress.Ready(newer), run())
        night.at(june(8, 8, 1))
        assertEquals(Progress.Installing(newer), run())
    }

    @Test
    fun `it waits while somebody is using the app`() {
        publish(newer)
        onScreen(true)
        assertEquals(Progress.Ready(newer), run())
    }

    @Test
    fun `without Android's OK it says once that a version is waiting`() {
        publish(newer)
        packages.setCanRequestPackageInstalls(false)
        assertEquals(Progress.Ready(newer), run())
        assertEquals(listOf("Version 9.9 is ready"), night.notices())
        night.clearNotices()
        run()
        assertEquals(emptyList(), night.notices())
    }

    @Test
    fun `being offline changes nothing`() {
        assertEquals(Progress.Unreachable, run())
        publish(newer)
        onScreen(true)
        assertEquals(Progress.Ready(newer), run())
        website.root.resolve("latest.json").delete()
        assertEquals(Progress.Ready(newer), run())
    }

    @Test
    fun `a download that is not what it says it is goes nowhere`() {
        publish(newer)
        packages.setPackageArchiveInfo(
            File(night.app.cacheDir, "update.part").path, PackageInfo().apply { packageName = "someone.else" },
        )
        assertEquals(Progress.Unreachable, run())
        assertTrue(night.app.packageManager.packageInstaller.mySessions.isEmpty())
    }

    @Test
    fun `if Android has a question it comes up, or waits as a notification`() {
        publish(newer)
        run()
        updates.asked(Intent("question"))
        assertEquals(Progress.Ready(newer), updates.progress.value)
        assertEquals(listOf("Version 9.9 is ready"), night.notices())

        run()
        onScreen(true)
        updates.asked(Intent("question"))
        assertEquals("question", shadowOf(night.app).nextStartedActivity.action)
    }

    @Test
    fun `after a refusal it starts over`() {
        publish(newer)
        run()
        updates.refused("no space")
        assertEquals(Progress.Refused(newer, "no space"), updates.progress.value)
        assertIs<Progress.Installing>(run())
    }
}
