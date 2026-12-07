package space.sgu.next

import android.app.Application

class NamiApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(filesDir)
        container.preloadReadOnly()
        AndroidKeepAlive.bind(this, container.backgroundWorkRepository)
    }
}
