package fleetkit.util.listeners

import com.fs.starfarer.api.GameState
import com.fs.starfarer.api.Global
import com.fs.starfarer.api.characters.PersonAPI
import com.fs.starfarer.api.fleet.FleetMemberAPI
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
    /** Last captain seen on a member and the poll it was last seen on. */
    private class Seen(var captain: PersonAPI?, var tick: Long)

    private val seen = WeakHashMap<FleetMemberAPI, Seen>()
    private var tick = 0L

    /** When true, the next poll that runs in the campaign records a baseline and reports nothing. */
    private var baselinePending = true

    fun getChangedAssignments(members: List<FleetMemberAPI>): List<OfficerChange> {
        if (Global.getCurrentState() != GameState.CAMPAIGN) return emptyList()

        val now = ++tick
        val recordingBaseline = baselinePending
        baselinePending = false
        var changed: MutableList<OfficerChange>? = null

        for (member in members) {
            val current = member.captain
            val entry = seen[member]

            if (entry == null) {
                seen[member] = Seen(current, now)
                if (recordingBaseline || current.isDefaultOrNull()) continue
                (changed ?: mutableListOf<OfficerChange>().also { changed = it })
                    .add(OfficerChange(member, null, current, newMember = true))
                continue
            }

            val wasPresent = entry.tick == now - 1
            entry.tick = now

            val previous = entry.captain
            if (previous === current) continue
            entry.captain = current
            if (previous.isDefaultOrNull() && current.isDefaultOrNull()) continue

            (changed ?: mutableListOf<OfficerChange>().also { changed = it })
                .add(OfficerChange(member, previous, current, newMember = !wasPresent))
        }

        return changed ?: emptyList()
    }

    fun reset() {
        seen.clear()
        tick = 0L
        baselinePending = true
    }

    private fun PersonAPI?.isDefaultOrNull() = this == null || isDefault
}