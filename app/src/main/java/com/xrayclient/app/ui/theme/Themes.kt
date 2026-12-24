package com.xrayclient.app.ui.theme

import androidx.compose.ui.graphics.Color

data class XrayTheme(
    val name: String,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val background: Color,
    val surface: Color,
    val onPrimary: Color,
    val onSecondary: Color,
    val onBackground: Color,
    val onSurface: Color,
    val error: Color = Color(0xFFB3261E),
    val isDark: Boolean = false,
    // Светлая палитра, которую нельзя подменять тёмными поверхностями M3 при системной тёмной теме.
    val forceLightPalette: Boolean = false,
    val primaryContainer: Color = primary,
    val onPrimaryContainer: Color = onPrimary,
    val surfaceVariant: Color = surface,
    val onSurfaceVariant: Color = onBackground,
    val outline: Color = onSurface.copy(alpha = 0.55f)
)

val XrayPurple = XrayTheme(
    name = "Фиолетовый",
    primary = Color(0xFF6750A4),
    secondary = Color(0xFF625B71),
    tertiary = Color(0xFF7D5260),
    background = Color(0xFFFFFBFE),
    surface = Color(0xFFFFFBFE),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF1C1B1F),
    onSurface = Color(0xFF1C1B1F)
)

val XrayOcean = XrayTheme(
    name = "Океан",
    primary = Color(0xFF006874),
    secondary = Color(0xFF37677F),
    tertiary = Color(0xFF47658F),
    background = Color(0xFFF5FDFF),
    surface = Color(0xFFF5FDFF),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF001F29),
    onSurface = Color(0xFF001F29)
)

val XrayForest = XrayTheme(
    name = "Лес",
    primary = Color(0xFF2E7D32),
    secondary = Color(0xFF386A4F),
    tertiary = Color(0xFF4A6B3C),
    background = Color(0xFFF5FBF5),
    surface = Color(0xFFF5FBF5),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF0A1F0A),
    onSurface = Color(0xFF0A1F0A)
)

val XraySunset = XrayTheme(
    name = "Закат",
    primary = Color(0xFFBF360C),
    secondary = Color(0xFF8C4B32),
    tertiary = Color(0xFF9C5A3E),
    background = Color(0xFFFFF8F5),
    surface = Color(0xFFFFF8F5),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF2B0E04),
    onSurface = Color(0xFF2B0E04)
)

val XrayMidnight = XrayTheme(
    name = "Полночь",
    primary = Color(0xFFD0BCFF),
    secondary = Color(0xFFCCC2DC),
    tertiary = Color(0xFFEFB8C8),
    background = Color(0xFF141218),
    surface = Color(0xFF1C1B1F),
    onPrimary = Color(0xFF381E72),
    onSecondary = Color(0xFF332D41),
    onBackground = Color(0xFFE6E1E5),
    onSurface = Color(0xFFE6E1E5),
    isDark = true
)

val XrayCyber = XrayTheme(
    name = "Кибер",
    primary = Color(0xFF00E5FF),
    secondary = Color(0xFF7C4DFF),
    tertiary = Color(0xFFFF4081),
    background = Color(0xFF0D0D1A),
    surface = Color(0xFF1A1A2E),
    onPrimary = Color(0xFF003847),
    onSecondary = Color(0xFF21005D),
    onBackground = Color(0xFFE0E0E0),
    onSurface = Color(0xFFE0E0E0),
    isDark = true
)

val XrayDesert = XrayTheme(
    name = "Пустыня",
    primary = Color(0xFFD4A574),
    secondary = Color(0xFF8B6914),
    tertiary = Color(0xFFC08A5A),
    background = Color(0xFFFFFAF0),
    surface = Color(0xFFFFFAF0),
    onPrimary = Color(0xFF3E2723),
    onSecondary = Color(0xFFFFFFFF),
    onBackground = Color(0xFF2C1810),
    onSurface = Color(0xFF2C1810)
)

val XrayArctic = XrayTheme(
    name = "Арктика",
    primary = Color(0xFF4FC3F7),
    secondary = Color(0xFF81D4FA),
    tertiary = Color(0xFFB3E5FC),
    background = Color(0xFFF0FAFF),
    surface = Color(0xFFF0FAFF),
    onPrimary = Color(0xFF002B36),
    onSecondary = Color(0xFF003347),
    onBackground = Color(0xFF0A1929),
    onSurface = Color(0xFF0A1929)
)

val XrayRose = XrayTheme(
    name = "Роза",
    primary = Color(0xFFAD1457),
    secondary = Color(0xFF880E4F),
    tertiary = Color(0xFFC2185B),
    background = Color(0xFFFFF0F5),
    surface = Color(0xFFFFF0F5),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF2D0A1A),
    onSurface = Color(0xFF2D0A1A)
)

val XrayEmber = XrayTheme(
    name = "Уголь",
    primary = Color(0xFFFF6F00),
    secondary = Color(0xFFE65100),
    tertiary = Color(0xFFFF8F00),
    background = Color(0xFF1A1A1A),
    surface = Color(0xFF242424),
    onPrimary = Color(0xFF000000),
    onSecondary = Color(0xFFFFFFFF),
    onBackground = Color(0xFFE0E0E0),
    onSurface = Color(0xFFE0E0E0),
    isDark = true
)

val XrayLavender = XrayTheme(
    name = "Лаванда",
    primary = Color(0xFF7E57C2),
    secondary = Color(0xFF5E35B1),
    tertiary = Color(0xFFAA00FF),
    background = Color(0xFFF8F0FF),
    surface = Color(0xFFF8F0FF),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF1A0A2E),
    onSurface = Color(0xFF1A0A2E)
)

val XrayTerracotta = XrayTheme(
    name = "Терракота",
    primary = Color(0xFF8D4A32),
    secondary = Color(0xFF77574E),
    tertiary = Color(0xFF6C5D2F),
    background = Color(0xFFFFF8F6),
    surface = Color(0xFFFFF8F6),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF201A18),
    onSurface = Color(0xFF201A18),
    primaryContainer = Color(0xFFFFDBCF),
    onPrimaryContainer = Color(0xFF3A0B00),
    surfaceVariant = Color(0xFFF5DED8),
    onSurfaceVariant = Color(0xFF53433F),
    outline = Color(0xFF85736E)
)

val XrayEmerald = XrayTheme(
    name = "Изумруд",
    primary = Color(0xFF006B5B),
    secondary = Color(0xFF4A635D),
    tertiary = Color(0xFF426277),
    background = Color(0xFFF4FBF7),
    surface = Color(0xFFF4FBF7),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF161D1B),
    onSurface = Color(0xFF161D1B),
    primaryContainer = Color(0xFF7EF8DF),
    onPrimaryContainer = Color(0xFF00201A),
    surfaceVariant = Color(0xFFDAE5E0),
    onSurfaceVariant = Color(0xFF3F4946),
    outline = Color(0xFF6F7976)
)

val XraySakura = XrayTheme(
    name = "Сакура",
    primary = Color(0xFF984061),
    secondary = Color(0xFF74565F),
    tertiary = Color(0xFF7C5635),
    background = Color(0xFFFFF8F8),
    surface = Color(0xFFFFF8F8),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF22191C),
    onSurface = Color(0xFF22191C),
    primaryContainer = Color(0xFFFFD9E2),
    onPrimaryContainer = Color(0xFF3E001D),
    surfaceVariant = Color(0xFFF2DDE1),
    onSurfaceVariant = Color(0xFF514347),
    outline = Color(0xFF837377)
)

val XrayGraphite = XrayTheme(
    name = "Графит",
    primary = Color(0xFFB9C2CF),
    secondary = Color(0xFFBFC7D5),
    tertiary = Color(0xFF9EC6E0),
    background = Color(0xFF101418),
    surface = Color(0xFF181C20),
    onPrimary = Color(0xFF24303D),
    onSecondary = Color(0xFF232C36),
    onBackground = Color(0xFFE1E5EA),
    onSurface = Color(0xFFE1E5EA),
    isDark = true,
    primaryContainer = Color(0xFF3A4553),
    onPrimaryContainer = Color(0xFFD5E0EE),
    surfaceVariant = Color(0xFF2A3138),
    onSurfaceVariant = Color(0xFFBFC7CF),
    outline = Color(0xFF89929B)
)

val XrayCopper = XrayTheme(
    name = "Медь",
    primary = Color(0xFFB05A35),
    secondary = Color(0xFF8A5340),
    tertiary = Color(0xFF6F5B2E),
    background = Color(0xFFFFF8F5),
    surface = Color(0xFFFFF8F5),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF221A16),
    onSurface = Color(0xFF221A16),
    primaryContainer = Color(0xFFFFDBCD),
    onPrimaryContainer = Color(0xFF3A0B00),
    surfaceVariant = Color(0xFFF5DED6),
    onSurfaceVariant = Color(0xFF53433C),
    outline = Color(0xFF85736B)
)

val XraySeaWave = XrayTheme(
    name = "Морская волна",
    primary = Color(0xFF00696E),
    secondary = Color(0xFF4A6365),
    tertiary = Color(0xFF4F5F7D),
    background = Color(0xFFF4FBFB),
    surface = Color(0xFFF4FBFB),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF161D1E),
    onSurface = Color(0xFF161D1E),
    primaryContainer = Color(0xFF6FF6FE),
    onPrimaryContainer = Color(0xFF002022),
    surfaceVariant = Color(0xFFDAE4E5),
    onSurfaceVariant = Color(0xFF3F4849),
    outline = Color(0xFF6F797A)
)

val XrayMandarin = XrayTheme(
    name = "Мандарин",
    primary = Color(0xFF8B4F00),
    secondary = Color(0xFF735A3E),
    tertiary = Color(0xFF59633A),
    background = Color(0xFFFFF8F3),
    surface = Color(0xFFFFF8F3),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF1F1B16),
    onSurface = Color(0xFF1F1B16),
    primaryContainer = Color(0xFFFFDCBE),
    onPrimaryContainer = Color(0xFF2C1600),
    surfaceVariant = Color(0xFFF1E0CF),
    onSurfaceVariant = Color(0xFF51453A),
    outline = Color(0xFF837468)
)

val XraySteel = XrayTheme(
    name = "Сталь",
    primary = Color(0xFF3F5F7F),
    secondary = Color(0xFF535F70),
    tertiary = Color(0xFF6B5778),
    background = Color(0xFFF8F9FF),
    surface = Color(0xFFF8F9FF),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF191C20),
    onSurface = Color(0xFF191C20),
    primaryContainer = Color(0xFFD2E4FF),
    onPrimaryContainer = Color(0xFF001D34),
    surfaceVariant = Color(0xFFDDE3EA),
    onSurfaceVariant = Color(0xFF41474D),
    outline = Color(0xFF72787E)
)

val XrayCobalt = XrayTheme(
    name = "Кобальт",
    primary = Color(0xFF254EDB),
    secondary = Color(0xFF5A5D72),
    tertiary = Color(0xFF77536D),
    background = Color(0xFFF9F9FF),
    surface = Color(0xFFF9F9FF),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF1A1B21),
    onSurface = Color(0xFF1A1B21),
    primaryContainer = Color(0xFFDCE1FF),
    onPrimaryContainer = Color(0xFF001454),
    surfaceVariant = Color(0xFFE2E1EC),
    onSurfaceVariant = Color(0xFF45464F),
    outline = Color(0xFF767680)
)

val XrayKhaki = XrayTheme(
    name = "Хаки",
    primary = Color(0xFF5F6142),
    secondary = Color(0xFF5F6058),
    tertiary = Color(0xFF3F6563),
    background = Color(0xFFF9FAEF),
    surface = Color(0xFFF9FAEF),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF1B1D16),
    onSurface = Color(0xFF1B1D16),
    primaryContainer = Color(0xFFE4E6BF),
    onPrimaryContainer = Color(0xFF1B1D05),
    surfaceVariant = Color(0xFFE3E4D5),
    onSurfaceVariant = Color(0xFF46483C),
    outline = Color(0xFF76786A)
)

val XrayAurora = XrayTheme(
    name = "Полярное сияние",
    primary = Color(0xFF7EF0C5),
    secondary = Color(0xFF8ED4FF),
    tertiary = Color(0xFFD8B4FF),
    background = Color(0xFF071318),
    surface = Color(0xFF101C21),
    onPrimary = Color(0xFF00382A),
    onSecondary = Color(0xFF00344A),
    onBackground = Color(0xFFD9E4E8),
    onSurface = Color(0xFFD9E4E8),
    isDark = true,
    primaryContainer = Color(0xFF00513E),
    onPrimaryContainer = Color(0xFF9BFDD4),
    surfaceVariant = Color(0xFF243238),
    onSurfaceVariant = Color(0xFFBECBD1),
    outline = Color(0xFF88959B)
)

val XrayCherry = XrayTheme(
    name = "Вишня",
    primary = Color(0xFF9B1B3F),
    secondary = Color(0xFF74565D),
    tertiary = Color(0xFF7B5634),
    background = Color(0xFFFFF8F8),
    surface = Color(0xFFFFF8F8),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF22191B),
    onSurface = Color(0xFF22191B),
    primaryContainer = Color(0xFFFFD9DF),
    onPrimaryContainer = Color(0xFF3F0016),
    surfaceVariant = Color(0xFFF2DDE0),
    onSurfaceVariant = Color(0xFF514346),
    outline = Color(0xFF837376)
)

val XrayFog = XrayTheme(
    name = "Туман",
    primary = Color(0xFF56636B),
    secondary = Color(0xFF5A6068),
    tertiary = Color(0xFF6A5D7C),
    background = Color(0xFFF7FAFC),
    surface = Color(0xFFF7FAFC),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF191C1E),
    onSurface = Color(0xFF191C1E),
    primaryContainer = Color(0xFFD9E6EF),
    onPrimaryContainer = Color(0xFF111E26),
    surfaceVariant = Color(0xFFDDE3E8),
    onSurfaceVariant = Color(0xFF41474B),
    outline = Color(0xFF71787C)
)

// ——— Новогодние темы: палитры соответствуют утверждённым рендерам ———
val XrayNewYearMoroz = XrayTheme(
    name = "Морозная ночь",
    primary = Color(0xFF91D4EF),
    secondary = Color(0xFFEAD999),
    tertiary = Color(0xFFB1ACFF),
    background = Color(0xFF061426),
    surface = Color(0xFF0D2034),
    onPrimary = Color(0xFF071E36),
    onSecondary = Color(0xFF2E240D),
    onBackground = Color(0xFFECF7FF),
    onSurface = Color(0xFFF1FAFF),
    isDark = true,
    primaryContainer = Color(0xFF1B3B52),
    onPrimaryContainer = Color(0xFFE4F8FF),
    surfaceVariant = Color(0xFF143149),
    onSurfaceVariant = Color(0xFF9BB9CA),
    outline = Color(0xFF6F95AA)
)

val XrayNewYearGinger = XrayTheme(
    name = "Пряничная сказка",
    primary = Color(0xFFE7B566),
    secondary = Color(0xFFB9E29A),
    tertiary = Color(0xFFF47E7A),
    background = Color(0xFF1D0D08),
    surface = Color(0xFF2B1510),
    onPrimary = Color(0xFF2B1608),
    onSecondary = Color(0xFF14310D),
    onBackground = Color(0xFFFFEAD2),
    onSurface = Color(0xFFFFF2DE),
    isDark = true,
    primaryContainer = Color(0xFF4A2618),
    onPrimaryContainer = Color(0xFFFFE3A3),
    surfaceVariant = Color(0xFF3A2017),
    onSurfaceVariant = Color(0xFFD8B8A2),
    outline = Color(0xFFA7846E)
)

val XrayNewYearRetro = XrayTheme(
    name = "Ретро-открытка",
    primary = Color(0xFFD2A75B),
    secondary = Color(0xFFD75F65),
    tertiary = Color(0xFFF3DFC0),
    background = Color(0xFF082A22),
    surface = Color(0xFF123D30),
    onPrimary = Color(0xFF2A1A05),
    onSecondary = Color(0xFF320B0F),
    onBackground = Color(0xFFF3E4C5),
    onSurface = Color(0xFFFFF2D4),
    isDark = true,
    primaryContainer = Color(0xFF245B48),
    onPrimaryContainer = Color(0xFFFFE7AD),
    surfaceVariant = Color(0xFF1B4D3C),
    onSurfaceVariant = Color(0xFFC8B98D),
    outline = Color(0xFF9C8B66)
)

val XrayNewYearAurora = XrayTheme(
    name = "Северное сияние",
    primary = Color(0xFF63E6D1),
    secondary = Color(0xFFFF9EDB),
    tertiary = Color(0xFFB394FF),
    background = Color(0xFF071726),
    surface = Color(0xFF0E2533),
    onPrimary = Color(0xFF03251F),
    onSecondary = Color(0xFF1B0940),
    onBackground = Color(0xFFE8FBF8),
    onSurface = Color(0xFFF0FFFC),
    isDark = true,
    primaryContainer = Color(0xFF124B4A),
    onPrimaryContainer = Color(0xFFB9FFF0),
    surfaceVariant = Color(0xFF183446),
    onSurfaceVariant = Color(0xFFA9C7D1),
    outline = Color(0xFF6B97A7)
)

val XrayNewYearBauble = XrayTheme(
    name = "Ёлочные шары",
    primary = Color(0xFFE8C57A),
    secondary = Color(0xFFD75D70),
    tertiary = Color(0xFFD7E7EA),
    background = Color(0xFF0A2A20),
    surface = Color(0xFF10382B),
    onPrimary = Color(0xFF261A05),
    onSecondary = Color(0xFF320B11),
    onBackground = Color(0xFFF5E9D0),
    onSurface = Color(0xFFFFF4DE),
    isDark = true,
    primaryContainer = Color(0xFF1D503D),
    onPrimaryContainer = Color(0xFFFFE7AD),
    surfaceVariant = Color(0xFF174838),
    onSurfaceVariant = Color(0xFFC9D4C1),
    outline = Color(0xFF8AA18F)
)

val XrayNewYearMorning = XrayTheme(
    name = "Снежное утро",
    primary = Color(0xFF3F9FD0),
    secondary = Color(0xFFD75B66),
    tertiary = Color(0xFF2F7DB5),
    background = Color(0xFFEAF6FC),
    surface = Color(0xFFF7FBFE),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF143244),
    onSurface = Color(0xFF123041),
    isDark = false,
    forceLightPalette = true,
    primaryContainer = Color(0xFFD9EEFA),
    onPrimaryContainer = Color(0xFF0B3147),
    surfaceVariant = Color(0xFFD8ECF6),
    onSurfaceVariant = Color(0xFF486778),
    outline = Color(0xFF7692A3)
)
