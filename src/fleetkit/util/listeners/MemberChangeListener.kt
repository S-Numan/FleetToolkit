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

    fun getChangedMembers(): List<MemberChange> {
        if (Global.getCurrentState() != GameState.CAMPAIGN) return emptyList()
        val fleetData = Global.getSector().playerFleet?.fleetData ?: return emptyList()

        val members = fleetData.membersListCopy
        val held = heldOnFleetScreen() // The fleet screen removes a picked-up ship from FleetData, so keep counting it in that situation.

        // Same size and every member already known means no change.
        val size = members.size + if (held != null && held !in members) 1 else 0
        if (size == lastMembers.size &&
            (held == null || held in lastMembers) &&
            members.all { it == null || it in lastMembers }
        ) return emptyList()

        val current = HashSet<FleetMemberAPI>(members.size + 1)
        members.filterNotNullTo(current)
        held?.let(current::add)
        if (current == lastMembers) return emptyList() // the size estimate can be off when the list holds nulls

        val previous = lastMembers
        lastMembers = current
        return buildList {
            current.filterNot(previous::contains).mapTo(this) { MemberChange(it, MemberChangeType.ADDED) }
            previous.filterNot(current::contains).mapTo(this) { MemberChange(it, MemberChangeType.REMOVED) }
        }
    }

    fun reset() {
        lastMembers = emptySet()
        getChangedMembers()
    }

    private fun heldOnFleetScreen(): FleetMemberAPI? {
        val ui = Global.getSector().campaignUI ?: return null
        if (ui.getActualCurrentTab() != CoreUITabId.FLEET) return null
        return BoxedFleetTab.get()?.getPickedUpMember()
    }
}