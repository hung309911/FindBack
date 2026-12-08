package com.findback.app.presentation.auth
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.usecase.Validation
import com.findback.app.presentation.AppViewModel

@Composable fun OnboardingScreen(onStart: () -> Unit, onLogin: () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Spacer(Modifier.height(4.dp))
            BrandLogo(large = true)
            WelcomeIllustration(Modifier.fillMaxWidth().aspectRatio(1.5f))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("Lost something?", "Bạn làm mất đồ?"), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                Text(tr("Find it back.", "Tìm lại ngay."), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
            }
            Text(tr("Lost & found for your campus,\ncommunity, and city.", "Kết nối đồ thất lạc trong trường học,\ncộng đồng và thành phố."), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple(Icons.Rounded.AutoAwesome, tr("Smart matching", "Gợi ý ghép đồ"), tr("Find similar reports faster.", "Tìm bài đăng có đồ vật tương tự.")), Triple(Icons.Rounded.Forum, tr("Private conversations", "Trò chuyện riêng tư"), tr("Connect without sharing your phone.", "Kết nối mà không cần công khai số điện thoại.")), Triple(Icons.Rounded.QrCode2, tr("QR protection", "Bảo vệ đồ bằng QR"), tr("Make your belongings easier to return.", "Giúp người nhặt được dễ liên hệ với bạn."))).forEach { (icon, title, body) ->
                    val accent = if (icon == Icons.Rounded.Forum)Color(0xFF3197EB) else MaterialTheme.colorScheme.primary
                    Surface(Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f)), shadowElevation = 1.dp) {
                        Column(Modifier.padding(horizontal = 9.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(shape = RoundedCornerShape(13.dp), color = accent.copy(alpha = .08f)) { Icon(icon, null, Modifier.padding(10.dp).size(24.dp), tint = accent) }
                            Text(uiText(title), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PrimaryButton(tr("Get started", "Bắt đầu"), onClick = onStart)
            TextButton(onLogin) { Text(tr("I already have an account", "Tôi đã có tài khoản")) }
        }
    }
}
@Composable fun LoginScreen(vm: AppViewModel, register: Boolean, onRegister: () -> Unit, onLogin: () -> Unit, onGoogle: () -> Unit, onLegal: (String) -> Unit) {
    val busy by vm.busy.collectAsState()
    LoginContent(
        register = register,
        busy = busy,
        onRegister = onRegister,
        onLogin = onLogin,
        onGoogle = onGoogle,
        onLegal = onLegal,
        onSubmit = { name, email, password -> vm.action { if (register) vm.repository.register(name, email, password) else vm.repository.login(email, password) } },
        onForgot = { email -> vm.action { vm.repository.forgotPassword(email); vm.message("If an account exists, a reset email has been sent.") } },
        onError = vm::message,
        isDemo = vm.repository.isDemo,
        onDemo = { vm.action { vm.repository.switchDemoUser("hung") } },
        googleEnabled = false,
        passwordResetEnabled = false,
    )
}
@Composable fun LoginContent(register: Boolean = false, busy: Boolean = false, onRegister: () -> Unit = {}, onLogin: () -> Unit = {}, onGoogle: () -> Unit = {}, onLegal: (String) -> Unit = {}, onSubmit: (String, String, String) -> Unit = { _, _, _ -> }, onForgot: (String) -> Unit = {}, onError: (String) -> Unit = {}, isDemo: Boolean = false, onDemo: () -> Unit = {}, googleEnabled: Boolean = false, passwordResetEnabled: Boolean = false) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var terms by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.fillMaxWidth()) {
            ParkBackdrop(Modifier.matchParentSize())
            Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BrandLogo()
                Spacer(Modifier.height(14.dp))
                Text(if (register)tr("Join the community", "Tham gia cộng đồng") else tr("Welcome back", "Chào mừng trở lại"), style = MaterialTheme.typography.headlineLarge)
                Text(tr("Your next happy reunion starts here.", "Bắt đầu hành trình tìm lại đồ của bạn."), Modifier.fillMaxWidth(.78f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(4.dp)) {
            listOf(false, true).forEach {tab ->
                Surface(Modifier.weight(1f).clickable(enabled = !busy) {if (tab)onRegister() else onLogin()}, shape = RoundedCornerShape(14.dp), color = if (register == tab)MaterialTheme.colorScheme.primaryContainer else Color.Transparent, shadowElevation = 0.dp) {
                    Text(if (tab)tr("Create Account", "Tạo tài khoản") else tr("Sign In", "Đăng nhập"), Modifier.padding(horizontal = 8.dp, vertical = 13.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge, color = if (register == tab)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (register)Field(name, {name = it}, tr("Full name", "Họ tên"))
        Field(email, {email = it}, "Email", keyboard = KeyboardType.Email)
        Field(password, {password = it}, tr("Password", "Mật khẩu"), password = true)
        if (register) {
            Field(confirm, {confirm = it}, tr("Confirm password", "Nhập lại mật khẩu"), password = true)
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(terms, {terms = it})
                TextButton({onLegal("terms")}, Modifier.weight(1f)) { Text(tr("I agree to the community guidelines", "Tôi đồng ý với quy tắc cộng đồng"), textAlign = TextAlign.Start) } }
        } else if (passwordResetEnabled)TextButton({onForgot(email)}, Modifier.align(Alignment.End), enabled = !busy) { Text(tr("Forgot password?", "Quên mật khẩu?")) }
        PrimaryButton(if (busy)tr("Please wait…", "Vui lòng đợi…") else if (register)tr("Create account", "Tạo tài khoản") else tr("Sign in", "Đăng nhập"), enabled = !busy) {
            val error = if (register)Validation.registration(name, email, password, confirm, terms) else Validation.login(email, password)
            if (error != null)onError(error) else onSubmit(name, email, password)
        }
        if (isDemo) {
            SecondaryButton(tr("Explore demo", "Trải nghiệm ngay (Chế độ Demo)"), enabled = !busy, onClick = onDemo)
        }
        if (googleEnabled) {
            Row(verticalAlignment = Alignment.CenterVertically) { HorizontalDivider(Modifier.weight(1f))
                Text(tr("  or  ", "  hoặc  "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider(Modifier.weight(1f)) }
            SecondaryButton(tr("Continue with Google", "Tiếp tục với Google"), enabled = !busy, onClick = onGoogle)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {Icon(Icons.Rounded.Lock, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(tr("Your email is not shown on public reports.", "Email của bạn không hiển thị trên bài đăng công khai."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)}
        TextButton({onLegal("privacy")}) { Text(tr("Privacy Policy", "Chính sách riêng tư")) }
    }
}
@Composable private fun WelcomeIllustration(modifier: Modifier = Modifier) {
    WelcomeArtwork(modifier.clip(RoundedCornerShape(22.dp)))
}
