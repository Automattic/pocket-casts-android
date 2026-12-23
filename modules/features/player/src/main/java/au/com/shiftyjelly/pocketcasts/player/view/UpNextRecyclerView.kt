package au.com.shiftyjelly.pocketcasts.player.view

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.recyclerview.widget.RecyclerView

/**
 * Reports every touch before the list handles it. [RecyclerView.OnItemTouchListener] can't be used for this,
 * as the listeners stop getting events when [androidx.recyclerview.widget.ItemTouchHelper] intercepts a drag.
 */
class UpNextRecyclerView(
    context: Context,
    attrs: AttributeSet?,
) : RecyclerView(context, attrs) {
    var onDispatchTouchEvent: ((MotionEvent) -> Unit)? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        onDispatchTouchEvent?.invoke(event)
        return super.dispatchTouchEvent(event)
    }
}
