package kg.qubat.ev

import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

/** Legacy charging scenarios use the isolated driver fixtures. The app launches in directory mode by default. */
class QubatAndroidTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle?) {
        setDemoFixtures(true)
        super.onCreate(arguments)
    }

    override fun finish(resultCode: Int, results: Bundle?) {
        setDemoFixtures(false)
        super.finish(resultCode, results)
    }

    private fun setDemoFixtures(enabled: Boolean) {
        targetContext.getSharedPreferences("qubat_instrumentation", 0)
            .edit().putBoolean("demo_driver_stations", enabled).commit()
    }
}
