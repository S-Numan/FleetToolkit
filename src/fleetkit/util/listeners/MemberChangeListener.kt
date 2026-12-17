package fleetkit.util.listeners

import com.fs.starfarer.api.GameState
import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CoreUITabId
import com.fs.starfarer.api.fleet.FleetMemberAPI
import org.magiclib.util.api.getActualCurrentTab
import org.magiclib.util.reflection.boxed.BoxedFleetTab
import java.util.concurrent.CopyOnWriteArrayList

enum class MemberChangeType { ADDED, REMOVED }

data class MemberChange(val member: FleetMemberAPI, val type: MemberChangeType)

fun interface MemberChangeListener {
    fun onFleetMemberChanged(change: MemberChange)
}

object MemberChangeEvents {
    private val listeners = CopyOnWriteArrayList<MemberChangeListener>()
    private val log = Global.getLogger(MemberChangeEvents::class.java)

    //fun getListeners(): List<MemberChangeListener> = listeners.toList()
    fun addListener(listener: MemberChangeListener) { listeners.addIfAbsent(listener) }
    fun removeListener(listener: MemberChangeListener) { listeners.remove(listener) }
    fun removeListenerOfClass(clazz: Class<out MemberChangeListener>) { listeners.removeAll { clazz.isInstance(it) } }
    fun hasListener(listener: MemberChangeListener) = listener in listeners
    fun hasListenerOfClass(clazz: Class<out MemberChangeListener>) = listeners.any { clazz.isInstance(it) }

    /** Call from ModPlugin.onNewGame/onGameLoad as this object outlives a save. */
    internal fun clearAll() = listeners.clear()

    internal fun notify(change: MemberChange) {
        for (listener in listeners) {
            try {
                listener.onFleetMemberChanged(change)
            } catch (e: Exception) {
                log.error("Member change listener ${listener.javaClass.name} failed", e)
            }
        }
    }

    internal fun notify(changes: Iterable<MemberChange>) = changes.forEach(::notify)
}

internal class MemberChangeTracker {
    private var lastMembers: Set<FleetMemberAPI> = emptySet()

    /** When true, the next poll that runs in the campaign records a baseline and reports nothing. */
    private var baselinePending = true

    fun getChangedMembers(members: List<FleetMemberAPI>): List<MemberChange> {
        if (Global.getCurrentState() != GameState.CAMPAIGN) return emptyList()

        val held = heldOnFleetScreen()?.takeIf { it !in members }// The fleet screen removes a picked-up ship from FleetData, so keep counting it in that situation.

        if (baselinePending) {
            baselinePending = false
            lastMembers = HashSet<FleetMemberAPI>(members.size + 1).apply {
                addAll(members)
                held?.let(::add)
            }
            return emptyList()
        }

        // Same size and every member already known means no change.
        if (members.size + (if (held != null) 1 else 0) == lastMembers.size &&
            (held == null || held in lastMembers) &&
            members.all { it in lastMembers }
        ) return emptyList()

        val current = HashSet<FleetMemberAPI>(members.size + 1)
        current.addAll(members)
        held?.let(current::add)

        val previous = lastMembers
        lastMembers = current
        return buildList {
            current.filterNot(previous::contains).mapTo(this) { MemberChange(it, MemberChangeType.ADDED) }
            previous.filterNot(current::contains).mapTo(this) { MemberChange(it, MemberChangeType.REMOVED) }
        }
    }

    fun reset() {
        lastMembers = emptySet()
        baselinePending = true
    }

    private fun heldOnFleetScreen(): FleetMemberAPI? {
        val ui = Global.getSector().campaignUI ?: return null
        if (ui.getActualCurrentTab() != CoreUITabId.FLEET) return null
        return BoxedFleetTab.get()?.getPickedUpMember()
    }
}