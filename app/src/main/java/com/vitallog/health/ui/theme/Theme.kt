package com.vitallog.health.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.vitallog.health.data.model.AppThemeMode
import com.vitallog.health.data.model.BloodPressureCategory
import com.vitallog.health.data.model.CouplingQuadrant
import com.vitallog.health.data.model.LabFlag
import com.vitallog.health.data.model.ReadinessTier
import com.vitallog.health.domain.CosmicRadiationTier

object VitalColors {
    val Teal = Color(0xFF14B8A6)          // Signature VitalLog Teal accent #14B8A6
    val TealBright = Color(0xFF5EEAD4)
    val TealDark = Color(0xFF0F766E)
    val Emerald = Color(0xFF10B981)
    val Cyan = Color(0xFF22D3EE)
    val Amber = Color(0xFFF59E0B)
    val Coral = Color(0xFFFF5252)
    val Violet = Color(0xFFA855F7)
    val Sky = Color(0xFF38BDF8)
    val Slate = Color(0xFF94A3B8)

    val OledSurface = Color(0xFF060E0E)
    val OledCard = Color(0xFF0B1617)
    val OledBorder = Color(0xFF163234)

    fun forReadiness(tier: ReadinessTier): Color = when (tier) {
        ReadinessTier.PEAK -> TealBright
        ReadinessTier.OPTIMAL -> Teal
        ReadinessTier.MODERATE -> Amber
        ReadinessTier.STRAINED -> Color(0xFFFB923C)
        ReadinessTier.RECOVERY_NEEDED -> Coral
    }

    fun forCoupling(q: CouplingQuadrant): Color = when (q) {
        CouplingQuadrant.PEAK_SUPERCOMPENSATION -> TealBright
        CouplingQuadrant.PRODUCTIVE_ADAPTATION -> Emerald
        CouplingQuadrant.FUNCTIONAL_OVERREACHING -> Amber
        CouplingQuadrant.OVERREACHING_WARNING -> Coral
        CouplingQuadrant.NON_TRAINING_STRESSOR -> Color(0xFFF43F5E)
        CouplingQuadrant.DETRAINING_BASELINE -> Sky
    }

    fun forBloodPressure(cat: BloodPressureCategory): Color = when (cat) {
        BloodPressureCategory.NORMAL -> Emerald
        BloodPressureCategory.ELEVATED -> Amber
        BloodPressureCategory.HYPOTENSION -> Sky
        BloodPressureCategory.HYPERTENSION_STAGE_1 -> Color(0xFFFB923C)
        BloodPressureCategory.HYPERTENSION_STAGE_2 -> Coral
        BloodPressureCategory.HYPERTENSIVE_CRISIS -> Color(0xFFEF4444)
    }

    fun forLabFlag(flag: LabFlag): Color = when (flag) {
        LabFlag.OPTIMAL -> Emerald
        LabFlag.BORDERLINE -> Amber
        LabFlag.LOW, LabFlag.HIGH -> Color(0xFFFB923C)
        LabFlag.CRITICAL_LOW, LabFlag.CRITICAL_HIGH -> Coral
    }

    fun forCosmicRadiation(tier: CosmicRadiationTier): Color = when (tier) {
        CosmicRadiationTier.NONE -> Slate
        CosmicRadiationTier.LOW -> Emerald
        CosmicRadiationTier.MODERATE -> Cyan
        CosmicRadiationTier.ELEVATED -> Amber
        CosmicRadiationTier.ABOVE_PUBLIC_LIMIT -> Color(0xFFFB923C)
        CosmicRadiationTier.ABOVE_AIRCREW_LIMIT -> Coral
    }
}

private val OledColorScheme = darkColorScheme(
    primary = VitalColors.Teal,
    onPrimary = Color(0xFF00201C),
    primaryContainer = Color(0xFF062F2C),
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = VitalColors.Cyan,
    onSecondary = Color(0xFF00242A),
    secondaryContainer = Color(0xFF082D35),
    onSecondaryContainer = Color(0xFFA5F3FC),
    tertiary = VitalColors.Amber,
    onTertiary = Color(0xFF2B1900),
    background = Color.Black,
    onBackground = Color(0xFFECF8F7),
    surface = Color.Black,
    onSurface = Color(0xFFECF8F7),
    surfaceVariant = VitalColors.OledCard,
    onSurfaceVariant = Color(0xFF9BB4B4),
    outline = VitalColors.OledBorder,
    error = VitalColors.Coral
)

private val DarkColorScheme = darkColorScheme(
    primary = VitalColors.Teal,
    onPrimary = Color(0xFF00201C),
    primaryContainer = Color(0xFF0C3C39),
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = VitalColors.Cyan,
    onSecondary = Color(0xFF00242A),
    secondaryContainer = Color(0xFF0D3944),
    onSecondaryContainer = Color(0xFFA5F3FC),
    tertiary = VitalColors.Amber,
    background = Color(0xFF081213),
    onBackground = Color(0xFFECF8F7),
    surface = Color(0xFF0D191B),
    onSurface = Color(0xFFECF8F7),
    surfaceVariant = Color(0xFF132528),
    onSurfaceVariant = Color(0xFFA2BCBC),
    outline = Color(0xFF213C40),
    error = VitalColors.Coral
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0D9488),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = Color(0xFFD97706),
    background = Color(0xFFF4FAFA),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE6F2F1),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626)
)

@Composable
fun VitalLogTheme(
    themeMode: AppThemeMode,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()

    val colors = when (themeMode) {
        AppThemeMode.OLED_BLACK -> OledColorScheme
        AppThemeMode.DARK -> DarkColorScheme
        AppThemeMode.LIGHT -> LightColorScheme
        AppThemeMode.SYSTEM -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (systemDark) DarkColorScheme else LightColorScheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colors,
        content = content
    )
}
