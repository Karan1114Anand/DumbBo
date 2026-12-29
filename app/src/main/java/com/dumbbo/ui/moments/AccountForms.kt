package com.dumbbo.ui.moments

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.dumbbo.BuildConfig
import com.dumbbo.data.moments.RemoteProfile
import com.dumbbo.ui.theme.LocalPalette
import kotlinx.coroutines.launch

@Composable
internal fun Field(
    value: String, onChange: (String) -> Unit, hint: String, style: TextStyle, modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false,
) {
    val p = LocalPalette.current
    BasicTextField(
        value = value, onValueChange = onChange, textStyle = style, cursorBrush = SolidColor(p.ink), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).border(1.dp, p.ink).padding(10.dp),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, style = style); inner() } },
    )
}

/** Sign in, sign up, verify the emailed code, and reset a forgotten password. */
@Composable
internal fun AuthForm(e: FriendsExtra, vm: FriendsViewModel, txt: TextStyle, bold: TextStyle) {
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    // Deliberately not saveable: a password is never written to saved instance state.
    var password by remember(e.step) { mutableStateOf("") }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    @Composable fun emailField() = Field(email, { email = it.take(254) }, "EMAIL", txt, keyboard = KeyboardType.Email)
    @Composable fun passwordField(hint: String) =
        Field(password, { password = it.take(72) }, hint, txt, keyboard = KeyboardType.Password, secret = true)
    @Composable fun codeField() = Field(code, { code = it.take(10) }, "6-DIGIT CODE", txt, keyboard = KeyboardType.Number)

    when (e.step) {
        AuthStep.SIGN_IN -> Section("SIGN IN", bold) {
            emailField()
            passwordField("PASSWORD")
            OutlineButton("SIGN IN", { vm.signIn(email, password) }, Modifier.fillMaxWidth(), enabled = !e.busy)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton("CREATE ACCOUNT", { vm.showStep(AuthStep.SIGN_UP) })
                OutlineButton("FORGOT?", { vm.showStep(AuthStep.FORGOT) })
            }
        }
        AuthStep.SIGN_UP -> Section("CREATE ACCOUNT", bold) {
            emailField()
            passwordField("PASSWORD (8 OR MORE)")
            OutlineButton("SEND CODE", { code = ""; vm.signUp(email, password) }, Modifier.fillMaxWidth(), enabled = !e.busy)
            OutlineButton("I HAVE AN ACCOUNT", { vm.showStep(AuthStep.SIGN_IN) })
        }
        AuthStep.VERIFY -> Section("VERIFY EMAIL", bold) {
            Text("CODE SENT TO ${e.email}", style = txt)
            codeField()
            OutlineButton("VERIFY", { vm.verify(code) }, Modifier.fillMaxWidth(), enabled = code.isNotBlank() && !e.busy)
            OutlineButton("SEND A NEW CODE", { vm.showStep(AuthStep.SIGN_UP) })
            OutlineButton("BACK TO SIGN IN", { vm.showStep(AuthStep.SIGN_IN) })
        }
        AuthStep.FORGOT -> Section("RESET PASSWORD", bold) {
            emailField()
            OutlineButton("SEND CODE", { code = ""; vm.forgot(email) }, Modifier.fillMaxWidth(), enabled = !e.busy)
            OutlineButton("BACK TO SIGN IN", { vm.showStep(AuthStep.SIGN_IN) })
        }
        AuthStep.RESET -> Section("NEW PASSWORD", bold) {
            Text("CODE SENT TO ${e.email}", style = txt)
            codeField()
            passwordField("NEW PASSWORD (8 OR MORE)")
            OutlineButton("SET PASSWORD", { vm.reset(code, password) }, Modifier.fillMaxWidth(), enabled = code.isNotBlank() && !e.busy)
            OutlineButton("BACK TO SIGN IN", { vm.showStep(AuthStep.SIGN_IN) })
        }
    }
    if ((e.step == AuthStep.SIGN_IN || e.step == AuthStep.SIGN_UP) && BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotEmpty()) {
        OutlineButton("CONTINUE WITH GOOGLE", {
            scope.launch {
                when (val r = GoogleSignIn.request(ctx, BuildConfig.GOOGLE_WEB_CLIENT_ID)) {
                    is GoogleSignIn.Result.Token -> vm.google(r.idToken, r.nonce)
                    GoogleSignIn.Result.Cancelled -> Unit
                    GoogleSignIn.Result.Failed -> vm.showMessage("GOOGLE SIGN-IN FAILED")
                }
            }
        }, Modifier.fillMaxWidth(), enabled = !e.busy)
    }
}

/** First-time profile ([current] null) or editing it. */
@Composable
internal fun ProfileForm(
    current: RemoteProfile?, e: FriendsExtra, vm: FriendsViewModel, txt: TextStyle, bold: TextStyle, onSaved: () -> Unit,
) {
    var username by rememberSaveable { mutableStateOf(current?.username.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(current?.name.orEmpty()) }
    var phone by rememberSaveable { mutableStateOf(current?.phone.orEmpty()) }
    var searchable by rememberSaveable { mutableStateOf(current?.searchable ?: true) }

    Section(if (current == null) "SET UP YOUR PROFILE" else "EDIT PROFILE", bold) {
        Field(username, { username = it.take(20); vm.checkUsername(username, current?.username.orEmpty()) }, "USERNAME", txt)
        e.usernameHint?.let { Text(it, style = txt) }
        Field(name, { name = it.take(20) }, "NAME", txt)
        Field(phone, { phone = it.take(24) }, "PHONE (OPTIONAL)", txt, keyboard = KeyboardType.Phone)
        CheckLine("Let others search for me", searchable, txt) { searchable = !searchable }
        Text("PEOPLE CAN FIND YOU BY EXACT USERNAME, EMAIL OR PHONE.", style = txt)
        OutlineButton(
            "SAVE PROFILE", { vm.saveProfile(username, name, phone, searchable, onSaved) }, Modifier.fillMaxWidth(),
            enabled = username.isNotBlank() && name.isNotBlank() && !e.busy,
        )
    }
}
