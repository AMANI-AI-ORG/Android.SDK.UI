package ai.amani.sdk.extentions

import androidx.navigation.NavController
import androidx.navigation.NavDirections

/**
 * @Author: @zekiamani
 * @Date: 22.12.2023
 */
fun NavController.navigateSafely(directions: NavDirections){
    try {
        currentDestination?.getAction(directions.actionId)?.destinationId?:return
        navigate(directions.actionId,directions.arguments,null)
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

/**
 * True while a fragment transition is running: both the outgoing and the incoming entry are
 * visible then. Independent of the host lifecycle, so a paused activity does not count as a
 * transition. The nav graph has no dialog destinations, which would also keep two entries visible.
 */
internal fun NavController.isInTransition(): Boolean = visibleEntries.value.size > 1