package app.nodkin

import androidx.lifecycle.ViewModelProvider
import org.junit.rules.ExternalResource

/**
 * Every Robolectric test gets a new app, but Android's shared view model factory keeps the first one,
 * so later tests would read an old database. This makes it forget.
 */
class FreshApp : ExternalResource() {
    override fun before() {
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").run {
            isAccessible = true
            set(null, null)
        }
    }
}
