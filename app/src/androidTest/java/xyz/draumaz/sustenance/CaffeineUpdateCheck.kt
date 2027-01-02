package xyz.draumaz.sustenance

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.PackageManager
import android.os.Bundle
import kotlinx.coroutines.runBlocking
import xyz.draumaz.sustenance.data.CaffeineLog
import xyz.draumaz.sustenance.data.Tabletka
import java.time.Instant
import java.util.UUID

/** Run with scripts/check-tabletka-updates.sh on an emulator. Each run writes one test dose. */
class CaffeineUpdateCheck : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        check(arguments?.getString("testDose") == "yes")
        start()
    }

    override fun onStart() {
        val context = targetContext
        val tabletka = Tabletka(context)
        check(context.packageName == "xyz.draumaz.sustenance.debug")
        check(tabletka.target == "xyz.draumaz.tabletka.debug")
        val legacy = "${tabletka.target}.permission.LOG_CAFFEINE"
        check(context.checkSelfPermission(legacy) == PackageManager.PERMISSION_DENIED) {
            "This check needs a Tabletka build without the legacy install grant"
        }
        val log = CaffeineLog(UUID.randomUUID(), "Update test", 25.0, Instant.now(), false)
        runBlocking {
            check(tabletka.available())
            check(tabletka.send(log) != Tabletka.Result.FAILED) { "Dose was not accepted" }
            check(tabletka.send(log) == Tabletka.Result.FAILED) { "Duplicate dose was accepted" }
        }
        finish(Activity.RESULT_OK, Bundle().apply { putString("result", "caffeine-update-ok") })
    }
}
