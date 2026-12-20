package org.coepoe.app.lembar.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import org.coepoe.app.lembar.R

@OptIn(ExperimentalTextApi::class)
private fun jakarta(weight: FontWeight) =
    Font(
        resId = R.font.plus_jakarta_sans,
        weight = weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
    )

// One variable font file covers every weight the Material type scale uses.
private val PlusJakartaSans =
    FontFamily(
        jakarta(FontWeight.Normal),
        jakarta(FontWeight.Medium),
        jakarta(FontWeight.SemiBold),
        jakarta(FontWeight.Bold),
    )

private val Default = Typography()

internal val LembarTypography =
    Typography(
        displayLarge = Default.displayLarge.copy(fontFamily = PlusJakartaSans),
        displayMedium = Default.displayMedium.copy(fontFamily = PlusJakartaSans),
        displaySmall = Default.displaySmall.copy(fontFamily = PlusJakartaSans),
        headlineLarge = Default.headlineLarge.copy(fontFamily = PlusJakartaSans),
        headlineMedium = Default.headlineMedium.copy(fontFamily = PlusJakartaSans),
        headlineSmall = Default.headlineSmall.copy(fontFamily = PlusJakartaSans),
        titleLarge = Default.titleLarge.copy(fontFamily = PlusJakartaSans),
        titleMedium = Default.titleMedium.copy(fontFamily = PlusJakartaSans),
        titleSmall = Default.titleSmall.copy(fontFamily = PlusJakartaSans),
        bodyLarge = Default.bodyLarge.copy(fontFamily = PlusJakartaSans),
        bodyMedium = Default.bodyMedium.copy(fontFamily = PlusJakartaSans),
        bodySmall = Default.bodySmall.copy(fontFamily = PlusJakartaSans),
        labelLarge = Default.labelLarge.copy(fontFamily = PlusJakartaSans),
        labelMedium = Default.labelMedium.copy(fontFamily = PlusJakartaSans),
        labelSmall = Default.labelSmall.copy(fontFamily = PlusJakartaSans),
    )
