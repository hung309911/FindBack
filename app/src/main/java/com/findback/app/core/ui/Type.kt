package com.findback.app.core.ui
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.sp
import com.findback.app.R
private val AppFont = FontFamily(Font(R.font.be_vietnam_pro_regular, FontWeight.Normal), Font(R.font.be_vietnam_pro_medium, FontWeight.Medium), Font(R.font.be_vietnam_pro_semibold, FontWeight.SemiBold), Font(R.font.be_vietnam_pro_bold, FontWeight.Bold))
val FindBackTypography = Typography(
displaySmall = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 37.sp, letterSpacing = (-.8).sp),
headlineLarge = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 33.sp, letterSpacing = (-.65).sp),
headlineMedium = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 30.sp, letterSpacing = (-.5).sp),
headlineSmall = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 28.sp),
titleLarge = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 26.sp, letterSpacing = (-.35).sp),
titleMedium = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = (-.2).sp),
titleSmall = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 19.sp),
bodyLarge = TextStyle(fontFamily = AppFont, fontSize = 15.sp, lineHeight = 23.sp),
bodyMedium = TextStyle(fontFamily = AppFont, fontSize = 13.sp, lineHeight = 20.sp),
bodySmall = TextStyle(fontFamily = AppFont, fontSize = 11.sp, lineHeight = 17.sp),
labelLarge = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 21.sp),
labelMedium = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp),
labelSmall = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 15.sp)
)
