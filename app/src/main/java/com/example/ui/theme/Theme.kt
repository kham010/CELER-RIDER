package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.example.i18n.AppLanguage
import com.example.i18n.AwidegStrings
import com.example.i18n.CodDepositStrings
import com.example.i18n.CodSettlementStrings
import com.example.i18n.DispatchStrings
import com.example.i18n.LiveTrackingStrings
import com.example.i18n.RiderStrings
import com.example.i18n.SharedUiStrings
import com.example.i18n.codDepositStringsFor
import com.example.i18n.codSettlementStringsFor
import com.example.i18n.dispatchStringsFor
import com.example.i18n.liveTrackingStringsFor
import com.example.i18n.riderStringsFor
import com.example.i18n.sharedUiStringsFor
import com.example.i18n.stringsFor

private val AwidegMoroccanNavyScheme = darkColorScheme(
    primary = ZelligeTerracottaStart,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A2416),
    onPrimaryContainer = ZelligeArchGold,
    secondary = ZelligeGold,
    onSecondary = MoroccanNavy,
    secondaryContainer = Color(0xFF282214),
    onSecondaryContainer = ZelligeArchGold,
    tertiary = ZelligeArchGold,
    onTertiary = MoroccanNavy,
    tertiaryContainer = ZelligeCobalt,
    onTertiaryContainer = ZelligeCream,
    background = MoroccanNavy,
    onBackground = NavyTextPrimary,
    surface = MoroccanNavySurface,
    onSurface = NavyTextPrimary,
    surfaceVariant = MoroccanNavyVariant,
    onSurfaceVariant = NavyTextSecondary,
    outline = MoroccanNavyOutline,
    error = StatusError,
    onError = Color(0xFF450A0A)
)

private val AwidegZelligeLightScheme = lightColorScheme(
    primary = ZelligeTerracottaEnd,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE4D1),
    onPrimaryContainer = Color(0xFF4A1D04),
    secondary = ZelligeCobalt,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7E6F5),
    onSecondaryContainer = Color(0xFF0E2942),
    tertiary = ZelligeGold,
    onTertiary = MoroccanNavy,
    tertiaryContainer = CreamSurfaceVariant,
    onTertiaryContainer = MoroccanNavy,
    background = CreamBackground,
    onBackground = CreamTextPrimary,
    surface = CreamSurface,
    onSurface = CreamTextPrimary,
    surfaceVariant = CreamSurfaceVariant,
    onSurfaceVariant = CreamTextSecondary,
    outline = CreamOutline,
    error = Color(0xFFBA1A1A),
    onError = Color.White
)

val LocalAwidegStrings = staticCompositionLocalOf { stringsFor(AppLanguage.FR) }
val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.FR }
val LocalSharedUiStrings = staticCompositionLocalOf { sharedUiStringsFor(AppLanguage.FR) }
val LocalRiderStrings = staticCompositionLocalOf { riderStringsFor(AppLanguage.FR) }
val LocalLiveTrackingStrings = staticCompositionLocalOf { liveTrackingStringsFor(AppLanguage.FR) }
val LocalDispatchStrings = staticCompositionLocalOf { dispatchStringsFor(AppLanguage.FR) }
val LocalCodSettlementStrings = staticCompositionLocalOf { codSettlementStringsFor(AppLanguage.FR) }
val LocalCodDepositStrings = staticCompositionLocalOf { codDepositStringsFor(AppLanguage.FR) }

@Composable
fun AwidegTheme(
    darkTheme: Boolean = true,
    language: AppLanguage = AppLanguage.FR,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AwidegMoroccanNavyScheme else AwidegZelligeLightScheme
    val strings = stringsFor(language)
    val sharedStrings: SharedUiStrings = sharedUiStringsFor(language)
    val riderStrings: RiderStrings = riderStringsFor(language)
    val liveTrackingStrings: LiveTrackingStrings = liveTrackingStringsFor(language)
    val dispatchStrings: DispatchStrings = dispatchStringsFor(language)
    val codSettlementStrings: CodSettlementStrings = codSettlementStringsFor(language)
    val codDepositStrings: CodDepositStrings = codDepositStringsFor(language)
    val layoutDirection = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalAwidegStrings provides strings,
        LocalSharedUiStrings provides sharedStrings,
        LocalRiderStrings provides riderStrings,
        LocalLiveTrackingStrings provides liveTrackingStrings,
        LocalDispatchStrings provides dispatchStrings,
        LocalCodSettlementStrings provides codSettlementStrings,
        LocalCodDepositStrings provides codDepositStrings,
        LocalAppLanguage provides language,
        LocalLayoutDirection provides layoutDirection
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = awidegTypography(useArabicFont = language == AppLanguage.AR),
            content = content
        )
    }
}
