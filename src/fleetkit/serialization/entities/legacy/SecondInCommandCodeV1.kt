package fleetkit.serialization.entities.legacy

import fleetkit.serialization.core.Codec
import fleetkit.serialization.core.Format
import fleetkit.serialization.entities.fleet.sic.DataSecondInCommand

/** FROZEN: DO NOT EDIT */
object SecondInCommandCodeV1 : Format<DataSecondInCommand.SecondInCommandData> {
    override val typeId = 'S'
    override val version = 1
    override fun sync(c: Codec, d: DataSecondInCommand.SecondInCommandData?) = DataSecondInCommand.SecondInCommandData(
        officers = c.list(d?.officers) { SecondInCommandOfficerCodeV1.sync(c, it) }.toMutableList(),
    )
}

/** FROZEN: DO NOT EDIT */
object SecondInCommandOfficerCodeV1 : Format<DataSecondInCommand.SecondInCommandOfficerData> {
    override val typeId = 's'
    override val version = 1
    override fun sync(c: Codec, d: DataSecondInCommand.SecondInCommandOfficerData?) = DataSecondInCommand.SecondInCommandOfficerData(
        person = c.opt(d?.person) { PersonCodeV1.sync(c, it) }!!,
        aptitudeId = c.str(d?.aptitudeId),
        skillPoints = c.int(d?.skillPoints),
        experiencePoints = c.float(d?.experiencePoints),
        activeSkillIDs = c.strList(d?.activeSkillIDs),
        assignedSlot = c.optInt(d?.assignedSlot),
        level = c.int(d?.level)
    )
}
