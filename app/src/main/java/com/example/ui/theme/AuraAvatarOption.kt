package com.example.ui.theme

import androidx.annotation.DrawableRes
import com.example.R

/**
 * Selectable companion character / avatar styles rendered across Aura's chat interface
 * and persisted locally via DataStore.
 */
enum class AuraAvatarOption(
    val displayName: String,
    val subtitle: String,
    @DrawableRes val drawableResId: Int
) {
    ORB(
        displayName = "Aurora Orb",
        subtitle = "Ethereal cosmic orb",
        drawableResId = R.drawable.img_aura_orb_1795434130087
    ),
    MALE(
        displayName = "Male",
        subtitle = "Orion companion",
        drawableResId = R.drawable.img_avatar_male_1795439119350
    ),
    FEMALE(
        displayName = "Female",
        subtitle = "Lyra companion",
        drawableResId = R.drawable.img_avatar_female_1795439120012
    )
}
