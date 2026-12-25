package tw.nekomimi.nekogram.utils

import org.telegram.messenger.ApplicationLoader
import org.telegram.ui.Components.Bulletin
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.LaunchActivity

object BottomProgress {

    private var layout: Bulletin.ProgressLayout? = null
    private var bulletin: Bulletin? = null
    private var finished = false

    @JvmStatic
    @JvmOverloads
    fun show(text: CharSequence, cancelLabel: CharSequence? = null, onCancel: (() -> Unit)? = null) {
        UIUtil.runOnUIThread {
            createBar(text, cancelLabel, onCancel)
        }
    }

    @JvmStatic
    fun showLoading(text: CharSequence, autoDismissMs: Long) {
        UIUtil.runOnUIThread {
            val bar = createBar(text, null, null)
            ApplicationLoader.applicationHandler.postDelayed({
                if (!finished && layout === bar) {
                    dismiss()
                }
            }, autoDismissMs)
        }
    }

    @JvmStatic
    fun update(text: CharSequence, progress: Float) {
        UIUtil.runOnUIThread {
            val bar = layout ?: return@runOnUIThread
            if (finished) return@runOnUIThread
            bar.textView.text = text
            bar.setProgress(progress)
            if (bar.parent == null) {
                attachCurrent()
            }
        }
    }

    @JvmStatic
    @JvmOverloads
    fun finish(text: CharSequence, autoHideMs: Long = 2600) {
        UIUtil.runOnUIThread {
            finished = true
            val bar = layout ?: return@runOnUIThread
            bar.textView.text = text
            bar.setProgress(1f)
            if (bar.parent == null) {
                attachCurrent()
            }
            ApplicationLoader.applicationHandler.postDelayed({
                if (layout === bar) {
                    dismiss()
                }
            }, autoHideMs)
        }
    }

    @JvmStatic
    fun dismiss() {
        finished = true
        UIUtil.runOnUIThread {
            detach()
        }
    }

    @JvmStatic
    fun isActive(): Boolean {
        UIUtil.runOnUIThread {
            if (finished && layout != null) {
                detach()
            }
        }
        return layout != null
    }

    private fun createBar(text: CharSequence, cancelLabel: CharSequence?, onCancel: (() -> Unit)?): Bulletin.ProgressLayout {
        detach()
        finished = false
        val ctx = ApplicationLoader.applicationContext
        val bar = Bulletin.ProgressLayout(ctx, null)
        bar.textView.text = text
        bar.setProgress(0f)
        if (cancelLabel != null && onCancel != null) {
            bar.setButton(Bulletin.UndoButton(ctx, true).setText(cancelLabel).setUndoAction { onCancel() })
        }
        layout = bar
        attachCurrent()
        return bar
    }

    private fun attachCurrent() {
        val bar = layout ?: return
        // A BulletinWindow made from the application context is a Dialog with no window token:
        // show() throws BadTokenException on the UI thread and the crash handler leaves a frozen zombie.
        val fragment = LaunchActivity.getSafeLastFragment() ?: return
        val b = BulletinFactory.of(fragment).create(bar, -1)
        try {
            b.show()
        } catch (e: Throwable) {
            return
        }
        bulletin = b
    }

    private fun detach() {
        val b = bulletin
        bulletin = null
        layout = null
        if (b != null) {
            runCatching { b.hide() }
        }
    }
}
