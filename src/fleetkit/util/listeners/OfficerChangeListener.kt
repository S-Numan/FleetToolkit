package fleetkit.util.listeners

import com.fs.starfarer.api.Global
import com.fs.starfarer.api.campaign.CoreUITabId
import com.fs.starfarer.api.characters.PersonAPI
import com.fs.starfarer.api.fleet.FleetMemberAPI
import org.magiclib.util.api.getActualCurrentTab
import org.magiclib.util.reflection.boxed.BoxedFleetTab
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList

data class OfficerChange(
    val member: FleetMemberAPI,
    val previous: PersonAPI?,
    val current: PersonAPI?,
    /** True when the member was not in the fleet on the previous poll. */
    val newMember: Boolean
)

fun interface OfficerChangeListener {
    fun onOfficerAssignmentChanged(change: OfficerChange)
}

object OfficerChangeEvents {
    private val listeners = CopyOnWriteArrayList<OfficerChangeListener>()
    private val log = Global.getLogger(OfficerChangeEvents::class.java)

    //fun getListeners(): List<OfficerChangeListener> = listeners.toList()
    fun addListener(listener: OfficerChangeListener) { listeners.addIfAbsent(listener) }
    fun removeListener(listener: OfficerChangeListener) { listeners.remove(listener) }
    fun removeListenerOfClass(clazz: Class<out OfficerChangeListener>) { listeners.removeAll { clazz.isInstance(it) } }
    fun hasListener(listener: OfficerChangeListener) = listener in listeners
    fun hasListenerOfClass(clazz: Class<out OfficerChangeListener>) = listeners.any { clazz.isInstance(it) }

    /** Call from ModPlugin.onNewGame/onGameLoad as this object outlives a save. */
    internal fun clearAll() = listeners.clear()

    internal fun notify(change: OfficerChange) {
        for (listener in listeners) {
            try {
                listener.onOfficerAssignmentChanged(change)
            } catch (e: Exception) {
                log.error("Officer change listener ${listener.javaClass.name} failed", e)
            }
        }
    }

    internal fun notify(changes: Iterable<OfficerChange>) = changes.forEach(::notify)
}

internal class OfficerChangeTracker {
    private val lastCaptain = WeakHashMap<FleetMemberAPI, PersonAPI?>()
    private var lastPresent: Set<FleetMemberAPI> = emptySet()

    fun getChangedAssignments(): List<OfficerChange> {
        val fleetData = Global.getSector()?.playerFleet?.fleetData ?: return emptyList()

        val present = HashSet<FleetMemberAPI>()
        var changed: MutableList<OfficerChange>? = null

        for (member in fleetData.membersListCopy) {
            if (member == null) continue
            present += member

            val current = member.captain
            val previous = lastCaptain[member]
            lastCaptain[member] = current

            if (previous === current) continue
            if (current.isDefaultOrNull() && previous.isDefaultOrNull()) continue

            if (changed == null) changed = mutableListOf()
            changed += OfficerChange(member, previous, current, newMember = member !in lastPresent)
        }

        lastPresent = present
        return changed ?: emptyList()
    }

    fun reset() {
        lastCaptain.clear()
        lastPresent = emptySet()
        getChangedAssignments()
    }

    private fun PersonAPI?.isDefaultOrNull() = this == null || isDefault
}