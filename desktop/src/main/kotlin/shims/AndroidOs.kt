package android.os

object SystemClock {
    private val t0 = System.nanoTime()
    fun uptimeMillis(): Long = (System.nanoTime() - t0) / 1_000_000
    fun elapsedRealtime(): Long = uptimeMillis()
}

object Build { object VERSION { const val SDK_INT = 36 } }

/** 메인(화면) 스레드 = AWT 이벤트 스레드. */
class Looper private constructor() {
    companion object {
        private val main = Looper()
        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper? = if (java.awt.EventQueue.isDispatchThread()) main else null
    }
}
