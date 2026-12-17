package fleetkit.features.autofit.lib

import com.fs.starfarer.api.campaign.CargoAPI
import com.fs.starfarer.api.campaign.econ.SubmarketAPI
import com.fs.starfarer.api.loading.FighterWingSpecAPI
import com.fs.starfarer.api.loading.WeaponSpecAPI
import com.fs.starfarer.api.plugins.AutofitPlugin

/** Include what the refit-screen and headless delegates have in common. */
internal interface FTAutofitDelegate : AutofitPlugin.AutofitPluginDelegate {
    fun addAvailableWeapon(weaponSpec: WeaponSpecAPI, count: Int, cargo: CargoAPI, submarket: SubmarketAPI?)
    fun addAvailableFighter(fighterSpec: FighterWingSpecAPI, count: Int, cargo: CargoAPI, submarket: SubmarketAPI?)
}