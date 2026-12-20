package com.xmessenger.app;

import androidx.fragment.app.FragmentActivity;
import androidx.biometric.BiometricPrompt;
import androidx.biometric.BiometricManager;
import androidx.core.content.ContextCompat;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.SecretKeyFactory;
import java.util.concurrent.Executor;

import android.os.CancellationSignal;

import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.CustomCredential;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.os.Bundle;
import android.os.Handler;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.text.InputType;
import android.app.AlertDialog;
import android.webkit.JavascriptInterface;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;
import java.nio.charset.StandardCharsets;

public class MainActivity extends FragmentActivity {
    // Эмулятор: 10.0.2.2. На телефоне с Termux: 127.0.0.1.
    private static final String SERVER = "http://127.0.0.1:8000";
    private final int BG = Color.rgb(16, 24, 32);
    private final int PANEL = Color.rgb(28, 42, 53);
    private final int ACCENT = Color.rgb(0, 191, 166);
    private final int TEXT = Color.rgb(255, 255, 255);
    private final int MUTED = Color.rgb(169, 186, 197);

    private String token = "";
    private String myName = "";
    private String chatUser = "";
    private int lastMessageId = 0;
    private LinearLayout root, content, messageList;
    private ScrollView chatScroll;
    private WebView homeWebView;
    private EditText messageInput;
    private Handler handler = new Handler();
    private Runnable poller;

    @Override public void onCreate(Bundle b) {
    super.onCreate(b);

    android.content.SharedPreferences prefs =
        getSharedPreferences("xmessenger", MODE_PRIVATE);

    token = prefs.getString("token", "");
    myName = prefs.getString("username", "");

    if (token.isEmpty()) {
        showPhoneWebPreview();
        return;
    }

    new Thread(() -> {
        try {
            JSONObject profile = request("GET", "/me", null, true);
            myName = profile.optString("username", myName);

            runOnUiThread(this::showChats);

        } catch (Exception e) {
            runOnUiThread(() -> {
                if (e.getMessage() != null &&
                    (e.getMessage().contains("401") ||
                     e.getMessage().contains("Требуется вход"))) {

                    prefs.edit()
                        .remove("token")
                        .remove("username")
                        .apply();
                    token = "";
                    myName = "";
                }

                showPhoneWebPreview();
            });
        }
    }).start();
}

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(radius);
        return d;
    }

    private TextView label(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(16, 20, 16, 20);
        l.setBackgroundColor(BG);
        return l;
    }

    private EditText edit(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true); e.setTextColor(TEXT); e.setHintTextColor(MUTED);
        e.setMinWidth(0); e.setMinimumWidth(0); e.setGravity(Gravity.CENTER_VERTICAL); e.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 60));
        e.setHint(hint); e.setPadding(16, 10, 16, 10);
        e.setBackground(shape(PANEL, 18));
        return e;
    }

    private Button button(String title) {
        Button b = new Button(this);
        b.setText(title); b.setTextColor(Color.WHITE);
        b.setAllCaps(false); b.setBackground(shape(ACCENT, 18));
        return b;
    }

    private void base(String title) {
        root = column();
        setContentView(root);
        TextView heading = label(title, 28, TEXT, true);
        heading.setPadding(0, 12, 0, 20);
        root.addView(heading);
    }

 private static final String GOOGLE_WEB_CLIENT_ID =
        "338896934198-bfcgg6gvdusptm2bm8la1srsgp71miat.apps.googleusercontent.com";

private void startGoogleSignIn() {
    try {
        CredentialManager credentialManager = CredentialManager.create(this);

        GetGoogleIdOption googleIdOption = new GetGoogleIdOption.Builder()
                .setServerClientId(GOOGLE_WEB_CLIENT_ID)
                .setFilterByAuthorizedAccounts(false)
                .setAutoSelectEnabled(false)
                .build();

        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build();

        credentialManager.getCredentialAsync(
                this,
                request,
                new CancellationSignal(),
                getMainExecutor(),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse response) {
                        try {
                            Credential credential = response.getCredential();

                            if (credential instanceof CustomCredential &&
                                    GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                            .equals(((CustomCredential) credential).getType())) {

                                GoogleIdTokenCredential googleCredential =
                                        GoogleIdTokenCredential.createFrom(
                                                ((CustomCredential) credential).getData()
                                        );

                                sendGoogleTokenToServer(googleCredential.getIdToken());
                            } else {
                                toast("Не удалось получить Google-аккаунт");
                            }
                        } catch (Exception e) {
                            toast("Ошибка Google-входа: " + e.getMessage());
                        }
                    }

                    @Override
                    public void onError(GetCredentialException e) {
                        toast("Google-вход: " + e.getMessage());
                    }
                }
        );
    } catch (Exception e) {
        toast("Ошибка запуска Google: " + e.getClass().getSimpleName() + ": " + e.getMessage());
    }
}

private void sendGoogleTokenToServer(String googleToken) {
    new Thread(() -> {
        HttpURLConnection conn = null;

        try {
            URL url = new URL(SERVER + "/auth/google");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Content-Type", "application/json");

            JSONObject body = new JSONObject();
            body.put("id_token", googleToken);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            int status = conn.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? conn.getInputStream() : conn.getErrorStream();

            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int count;

            while ((count = stream.read(chunk)) != -1) {
                buffer.write(chunk, 0, count);
            }

            JSONObject result = new JSONObject(buffer.toString("UTF-8"));

            if (status >= 200 && status < 300) {
                String appToken = result.getString("token");
                String username = result.getJSONObject("user").getString("username");

                runOnUiThread(() ->
                        new WebAppBridge().registrationSuccess(appToken, username)
                );
            } else {
                String error = result.optString("detail", "Ошибка входа");
                runOnUiThread(() -> toast(error));
            }

        } catch (Exception e) {
            runOnUiThread(() -> toast("Ошибка соединения: " + e.getMessage()));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }).start();
}


private String hashPin(String pin, byte[] salt) {
    PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, 120000, 256);
    try {
        byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).getEncoded();
        return Base64.encodeToString(hash, Base64.NO_WRAP);
    } catch (Exception e) {
        android.util.Log.e("PULSE", "PIN hash error", e);
        return "";
    } finally {
        spec.clearPassword();
    }
}

private class WebAppBridge {
    @JavascriptInterface
    public void signInWithGoogle() {
        runOnUiThread(() -> startGoogleSignIn());
    }

    @JavascriptInterface
    public void chooseAvatar() {
        runOnUiThread(() -> {toast("Android: нажатие на аватар получено");
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            startActivityForResult(
                Intent.createChooser(intent, "Выберите фото"),
                412
            );
        });
    }
   @JavascriptInterface
    public void addAccount() {
        runOnUiThread(() -> showAuth());
    }

    @JavascriptInterface
    public String getToken() {
        return token == null ? "" : token;
    }

    @JavascriptInterface
    public String getCurrentUsername() {
        return myName == null ? "" : myName;
    }

    @JavascriptInterface
    public String getAccounts() {
        try {
            JSONArray stored = new JSONArray(
                getSharedPreferences("xmessenger", MODE_PRIVATE)
                    .getString("accounts", "[]")
            );

            JSONArray result = new JSONArray();

            for (int i = 0; i < stored.length(); i++) {
                JSONObject account = stored.getJSONObject(i);
                JSONObject safeAccount = new JSONObject();
                safeAccount.put("username", account.optString("username"));
                result.put(safeAccount);
            }

            return result.toString();
        } catch (Exception e) {
            android.util.Log.e("XMessenger", "Get accounts error", e);
            return "[]";
        }
    }

    @JavascriptInterface
    public void switchAccount(String username) {
        android.content.SharedPreferences prefs =
            getSharedPreferences("xmessenger", MODE_PRIVATE);

        try {
            JSONArray accounts = new JSONArray(
                prefs.getString("accounts", "[]")
            );

            for (int i = 0; i < accounts.length(); i++) {
                JSONObject account = accounts.getJSONObject(i);

                if (account.optString("username").equals(username)) {
                    token = account.getString("token");
                    myName = username;

                    prefs.edit()
                        .putString("token", token)
                        .putString("username", myName)
                        .apply();

                    runOnUiThread(() -> {
                        stopPolling();
                        showChats();
                    });
                    return;
                }
            }
        } catch (Exception e) {
            android.util.Log.e("XMessenger", "Switch account error", e);
        }
    }

@JavascriptInterface
    public boolean setPin(String pin) {
        if (pin == null || !pin.matches("[0-9]{4,8}")) return false;
        try {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            String hash = hashPin(pin, salt);
            if (hash.isEmpty()) return false;
            getSharedPreferences("xmessenger", MODE_PRIVATE).edit()
                    .putString("security_pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString("security_pin_hash", hash)
                    .apply();
            return true;
        } catch (Exception e) {
            android.util.Log.e("PULSE", "Set PIN error", e);
            return false;
        }
    }

    @JavascriptInterface
    public boolean verifyPin(String pin) {
        if (pin == null || !pin.matches("[0-9]{4,8}")) return false;
        try {
            android.content.SharedPreferences prefs = getSharedPreferences("xmessenger", MODE_PRIVATE);
            String saltText = prefs.getString("security_pin_salt", "");
            String savedHash = prefs.getString("security_pin_hash", "");
            if (saltText.isEmpty() || savedHash.isEmpty()) return false;
            byte[] salt = Base64.decode(saltText, Base64.NO_WRAP);
            byte[] actual = Base64.decode(hashPin(pin, salt), Base64.NO_WRAP);
            byte[] expected = Base64.decode(savedHash, Base64.NO_WRAP);
            return MessageDigest.isEqual(actual, expected);
        } catch (Exception e) {
            android.util.Log.e("PULSE", "Verify PIN error", e);
            return false;
        }
    }

    @JavascriptInterface
    public boolean isPinEnabled() {
        return getSharedPreferences("xmessenger", MODE_PRIVATE).contains("security_pin_hash");
    }

    @JavascriptInterface
    public void removePin() {
        getSharedPreferences("xmessenger", MODE_PRIVATE).edit()
                .remove("security_pin_salt")
                .remove("security_pin_hash")
                .remove("security_biometric_enabled")
                .apply();
    }

        @JavascriptInterface
        public boolean canUseBiometric() {
            return BiometricManager.from(MainActivity.this)
                    .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    == BiometricManager.BIOMETRIC_SUCCESS;
        }

        @JavascriptInterface
        public boolean isBiometricEnabled() {
            return getSharedPreferences("xmessenger", MODE_PRIVATE)
                    .getBoolean("security_biometric_enabled", false);
        }

        @JavascriptInterface
        public void setBiometricEnabled(boolean enabled) {
            getSharedPreferences("xmessenger", MODE_PRIVATE).edit()
                    .putBoolean("security_biometric_enabled", enabled)
                    .apply();
        }

        @JavascriptInterface
        public void authenticateBiometric() {
            runOnUiThread(() -> {
                if (!canUseBiometric()) {
                    if (homeWebView != null) {
                        homeWebView.evaluateJavascript(
                                "window.onBiometricResult && window.onBiometricResult(false);", null);
                    }
                    return;
                }

                Executor executor = ContextCompat.getMainExecutor(MainActivity.this);
                BiometricPrompt prompt = new BiometricPrompt(
                        MainActivity.this,
                        executor,
                        new BiometricPrompt.AuthenticationCallback() {
                            @Override
                            public void onAuthenticationSucceeded(
                                    BiometricPrompt.AuthenticationResult result) {
                                super.onAuthenticationSucceeded(result);
                                if (homeWebView != null) {
                                    homeWebView.evaluateJavascript(
                                            "window.onBiometricResult && window.onBiometricResult(true);", null);
                                }
                            }

                            @Override
                            public void onAuthenticationError(int errorCode, CharSequence errString) {
                                super.onAuthenticationError(errorCode, errString);
                                if (homeWebView != null) {
                                    homeWebView.evaluateJavascript(
                                            "window.onBiometricResult && window.onBiometricResult(false);", null);
                                }
                            }
                        });

                BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                        .setTitle("PULSE")
                        .setSubtitle("Подтвердите личность")
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                        .setNegativeButtonText("Отмена")
                        .build();

                prompt.authenticate(info);
            });
        }

        @JavascriptInterface
        public void registrationSuccess(String authToken, String username) {
            if (authToken == null || authToken.length() > 2048 ||
                !authToken.matches("[A-Za-z0-9._-]+")) {
                runOnUiThread(() -> toast("Некорректный токен авторизации"));
                return;
            }

            if (username == null ||
                !username.matches("[A-Za-z0-9_]{3,24}")) {
                runOnUiThread(() -> toast("Некорректное имя пользователя"));
                return;
            }

            runOnUiThread(() -> {
                token = authToken;
                myName = username;
                saveAccount(authToken, username);
                showChats();
            });
        }
        @JavascriptInterface
        public void openSearch() {
            runOnUiThread(() -> showSearch());
        }

        @JavascriptInterface
public void openProfile() {
    runOnUiThread(() -> {
        if (homeWebView != null) {
            homeWebView.loadUrl("file:///android_asset/profile.html");
        }
    });
}

@JavascriptInterface
public void openSettings() {
    runOnUiThread(() -> {
        if (homeWebView != null) {
            homeWebView.loadUrl("file:///android_asset/settings.html");
        }
    });
}

@JavascriptInterface
public void goChats() {
    runOnUiThread(() -> {
        if (homeWebView != null) {
            homeWebView.loadUrl("file:///android_asset/home.html");
        }
    });
}

@JavascriptInterface
public void showToast(String message) {
    runOnUiThread(() -> toast(message));
}

@JavascriptInterface
public void logout() {
    runOnUiThread(() -> {
        stopPolling();
        token = null;
        myName = "";
        getSharedPreferences("xmessenger", MODE_PRIVATE)
            .edit()
            .remove("token")
            .remove("username")
            .apply();
        showLogin();
    });
}

        @JavascriptInterface
        public void openChat(String username) {
            runOnUiThread(() -> MainActivity.this.openChat(username));
        }
@JavascriptInterface
public void sendChatMessage(String username, String body) {
    if (username == null || body == null ||
            body.trim().isEmpty()) return;

    if (!username.equals(chatUser)) return;

    new Thread(() -> {
        try {
            JSONObject data = new JSONObject();
            data.put("to_username", username);
            data.put("body", body.trim());

            request("POST", "/messages", data, true);

            loadChatMessages();

        } catch (Exception e) {
            runOnUiThread(() ->
                toast("Не отправлено: " + e.getMessage()));
        }
    }).start();
}       @JavascriptInterface
public void loadChatMessages() {
    final String target = chatUser;

    new Thread(() -> {
        try {
            int afterId = lastMessageId;

            JSONArray arr = request(
                "GET",
                "/messages/" +
                URLEncoder.encode(target, "UTF-8") +
                "?after=" + afterId,
                null,
                true
            ).getJSONArray("items");

            runOnUiThread(() -> {
                if (!target.equals(chatUser) || homeWebView == null) return;

                for (int i = 0; i < arr.length(); i++) {
                    lastMessageId = Math.max(
                        lastMessageId,
                        arr.optJSONObject(i).optInt("id")
                    );
                }

                homeWebView.evaluateJavascript(
                    "renderMessages(" + arr.toString() + ")",
                    null
                );
            });

        } catch (Exception e) {
            android.util.Log.e("XMessenger", "Chat load error", e);
        }
    }).start();
}
        @JavascriptInterface
        public void loadChats() {
            new Thread(() -> {
                try {
                    JSONArray chats = request("GET", "/chats", null, true)
                        .getJSONArray("items");

                    runOnUiThread(() -> {
                        if (homeWebView != null) {
                            homeWebView.evaluateJavascript(
                                "renderChats(" + chats.toString() + ")", null);
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> toast(
                        "Не удалось загрузить чаты: " + e.getMessage()));
                }
            }).start();
        }
    }

    private void showPhoneWebPreview() {
        LinearLayout layout = column();
        setContentView(layout);

        WebView web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.addJavascriptInterface(new WebAppBridge(), "Android");
        web.getSettings().setDomStorageEnabled(true);
        layout.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));

        web.loadUrl("file:///android_asset/index.html");
    }

    private void showAuth() {
        base("XMessenger");

        TextView logo = label("X", 64, ACCENT, true);
        logo.setGravity(Gravity.CENTER);
        root.addView(logo, params(-1, 110, 0, 20));

        TextView subtitle = label(
            "Общение без границ", 20, TEXT, true);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle);

        TextView description = label(
            "Общайтесь, делитесь и оставайтесь на связи.",
            14, MUTED, false);
        description.setGravity(Gravity.CENTER);
        description.setPadding(0, 12, 0, 35);
        root.addView(description);

        Button start = button("Начать");
        root.addView(start, params(-1, 56, 0, 12));
        start.setOnClickListener(v -> showPhoneWebPreview());

        Button login = button("У меня уже есть аккаунт");
        login.setBackground(shape(PANEL, 18));
        root.addView(login, params(-1, 56, 0, 12));
        login.setOnClickListener(v -> showLogin());
    }

    private void showPhoneRegistration() {
        base("Ваш номер телефона");

        root.addView(label(
            "Введите номер, чтобы зарегистрироваться в XMessenger.",
            15, MUTED, false));

        EditText phone = edit("+380 XX XXX XX XX");
        phone.setInputType(3);
        root.addView(phone, params(-1, 58, 0, 20));

        TextView status = label("", 14, MUTED, false);
        root.addView(status);

        Button next = button("Продолжить");
        root.addView(next, params(-1, 56, 0, 16));

        next.setOnClickListener(v -> {
            String number = phone.getText().toString().trim();
            if (!number.matches("\\+?[0-9 ]{10,16}")) {
                status.setText("Проверьте номер телефона.");
                return;
            }
            status.setText(
                "Номер принят. Для отправки SMS подключим сервис подтверждения.");
        });

        Button back = button("Назад");
        back.setBackground(shape(PANEL, 18));
        root.addView(back, params(-1, 52, 0, 12));
        back.setOnClickListener(v -> showAuth());
    }

    private void showLogin() {
        root = column();
        root.setGravity(Gravity.TOP);
        setContentView(root);

        View topSpace = new View(this);
        root.addView(topSpace, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(form, new LinearLayout.LayoutParams(-1, -2));

        TextView heading = label("Вход в XMessenger", 28, TEXT, true);
        heading.setGravity(Gravity.CENTER);
        form.addView(heading, params(-1, -2, 0, 28));

        EditText username = edit("Имя пользователя");
        EditText password = edit("Пароль");
        password.setInputType(129);

        form.addView(username, params(-1, 64, 0, 16));
        form.addView(password, params(-1, 64, 0, 16));

        TextView status = label("", 13, MUTED, false);
        form.addView(status, params(-1, -2, 0, 8));

        Button login = button("Войти");
        form.addView(login, params(-1, 60, 0, 20));
        login.setOnClickListener(v -> authCall(
            "/login", username.getText().toString(),
            password.getText().toString(), "", "", status));

        Button back = button("Назад");
        back.setBackground(shape(PANEL, 18));
        form.addView(back, params(-1, 54, 0, 12));
        back.setOnClickListener(v -> showAuth());

        View bottomSpace = new View(this);
        root.addView(bottomSpace, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private LinearLayout.LayoutParams params(int w, int h, int left, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.leftMargin = left; p.bottomMargin = bottom; return p;
    }

    private void authCall(String path, String user, String pass,
                          String firstName, String lastName, TextView status) {
        final String cleanUser = user.trim();

        if (cleanUser.length() < 3) {
            status.setText("Логин должен содержать минимум 3 символа.");
            return;
        }

        if (!cleanUser.matches("[a-zA-Z0-9_]+")) {
            status.setText("Используй только английские буквы, цифры и _.");
            return;
        }

        if (pass.length() < 6) {
            status.setText("Пароль должен содержать минимум 6 символов.");
            return;
        }

        status.setText("Подключение...");
        new Thread(() -> {
            try {
                JSONObject data = new JSONObject();
                data.put("username", cleanUser);
                data.put("password", pass);
                data.put("first_name", firstName);
                data.put("last_name", lastName);
                JSONObject result = request("POST", path, data, false);
                token = result.getString("token");
                myName = result.getJSONObject("user").getString("username");
                saveAccount(token, myName);
                runOnUiThread(this::showChats);

                } catch (Exception e) {
                runOnUiThread(() -> status.setText("Ошибка: " + e.getMessage()));
                }
        }).start();
    }

   private void saveAccount(String authToken, String username) {
    try {
        android.content.SharedPreferences prefs =
            getSharedPreferences("xmessenger", MODE_PRIVATE);

        JSONArray accounts = new JSONArray(
            prefs.getString("accounts", "[]")
        );

        JSONObject updated = new JSONObject();
        updated.put("username", username);
        updated.put("token", authToken);

        boolean found = false;

        for (int i = 0; i < accounts.length(); i++) {
            JSONObject account = accounts.getJSONObject(i);

            if (account.optString("username").equals(username)) {
                accounts.put(i, updated);
                found = true;
                break;
            }
        }

        if (!found) accounts.put(updated);

        prefs.edit()
            .putString("accounts", accounts.toString())
            .putString("token", authToken)
            .putString("username", username)
            .apply();

    } catch (Exception e) {
        android.util.Log.e("XMessenger", "Save account error", e);
    }
}
 private JSONObject request(String method, String path, JSONObject body, boolean auth) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(SERVER + path).openConnection();
        c.setRequestMethod(method); c.setConnectTimeout(7000); c.setReadTimeout(7000);
        if (auth) c.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[2048]; int n;
        while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
        String response = out.toString("UTF-8");
        c.disconnect();
        if (code >= 400) {
            try { throw new Exception(new JSONObject(response).optString("detail", "HTTP " + code)); }
            catch (JSONException ignored) { throw new Exception("HTTP " + code); }
        }
        return response.startsWith("[") ? new JSONObject().put("items", new JSONArray(response)) : new JSONObject(response);
    }

    private void showChats() {
        stopPolling();

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(17, 24, 32));
        setContentView(root);

        homeWebView = new WebView(this);
        homeWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message)
                    .setPositiveButton("ОК", (dialog, which) -> result.confirm())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message)
                    .setPositiveButton("ОК", (dialog, which) -> result.confirm())
                    .setNegativeButton("Отмена", (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
                EditText input = new EditText(MainActivity.this);
                input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
                new AlertDialog.Builder(MainActivity.this)
                    .setMessage(message)
                    .setView(input)
                    .setPositiveButton("ОК", (dialog, which) -> result.confirm(input.getText().toString()))
                    .setNegativeButton("Отмена", (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
                return true;
            }
        });
        homeWebView.getSettings().setJavaScriptEnabled(true);
        homeWebView.getSettings().setDomStorageEnabled(true);
        homeWebView.addJavascriptInterface(new WebAppBridge(), "Android");

        root.addView(homeWebView, new LinearLayout.LayoutParams(-1, -1));
        homeWebView.loadUrl("file:///android_asset/home.html");
    }

    private void showProfile() {
        stopPolling();
        base("Мой профиль");

        TextView avatar = label(myName.substring(0, 1).toUpperCase(), 34, Color.WHITE, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(shape(ACCENT, 100));
        root.addView(avatar, params(90, 90, 0, 18));

        TextView status = label("Загрузка профиля...", 14, MUTED, false);
        root.addView(status);

        new Thread(() -> {
            try {
                JSONObject profile = request("GET", "/me", null, true);
                runOnUiThread(() -> {
                    root.removeView(status);

                    EditText first = edit("Имя");
                    EditText last = edit("Фамилия");
                    EditText bio = edit("О себе");

                    first.setText(profile.optString("first_name", ""));
                    last.setText(profile.optString("last_name", ""));
                    bio.setText(profile.optString("bio", ""));

                    root.addView(label("@" + myName, 16, MUTED, true));
                    root.addView(first, params(-1, 54, 0, 10));
                    root.addView(last, params(-1, 54, 0, 10));
                    root.addView(bio, params(-1, 54, 0, 10));

                    Button save = button("Сохранить профиль");
                    root.addView(save, params(-1, 58, 0, 20));

                    TextView result = label("", 14, MUTED, false);
                    root.addView(result);

                    save.setOnClickListener(v -> {
                        save.setEnabled(false);
                        new Thread(() -> {
                            try {
                                JSONObject data = new JSONObject();
                                data.put("first_name", first.getText().toString());
                                data.put("last_name", last.getText().toString());
                                data.put("bio", bio.getText().toString());
                                request("POST", "/profile", data, true);
                                runOnUiThread(() -> {
                                    result.setText("Профиль сохранён!");
                                    save.setEnabled(true);
                                });
                            } catch (Exception e) {
                                runOnUiThread(() -> {
                                    result.setText("Ошибка: " + e.getMessage());
                                    save.setEnabled(true);
                                });
                            }
                        }).start();
                    });
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Ошибка: " + e.getMessage()));
            }
        }).start();
    }

    private void loadChats() {
        new Thread(() -> {
            try {
                JSONArray arr = request("GET", "/chats", null, true).getJSONArray("items");
                runOnUiThread(() -> {
                    content.removeAllViews();
                    if (arr.length() == 0) {
                        content.addView(label("Пока нет чатов. Нажми «Написать пользователю».", 14, MUTED, false));
                    }
                    for (int i=0; i<arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        String name = o.optString("username");
                        String last = o.optString("last_message", "Начни общение");
                        LinearLayout row = new LinearLayout(this);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(12, 10, 12, 10);

                        TextView avatar = label(name.substring(0, 1).toUpperCase(), 22, Color.WHITE, true);
                        avatar.setGravity(Gravity.CENTER);
                        avatar.setBackground(shape(Color.rgb(0, 191, 166), 60));
                        row.addView(avatar, params(50, 50, 0, 0));

                        LinearLayout details = new LinearLayout(this);
                        details.setOrientation(LinearLayout.VERTICAL);
                        details.setPadding(12, 0, 0, 0);
                        details.addView(label("@" + name, 16, TEXT, true));
                        TextView preview = label(last, 13, MUTED, false);
                        preview.setMaxLines(1);
                        preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        details.addView(preview);
                        row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));

                        View line = new View(this);
                        line.setBackgroundColor(Color.rgb(45, 58, 72));
                        LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, 1);
                        lineParams.leftMargin = 62;
                        content.addView(row, params(-1, -2, 0, 0));
                        content.addView(line, lineParams);
                        row.setOnClickListener(v -> openChat(name));
                    }
                });
            } catch (Exception e) { runOnUiThread(() -> toast("Не удалось загрузить чаты: " + e.getMessage())); }
        }).start();
    }

    private void showSearch() {
        base("Найти пользователя");
        EditText query = edit("Имя пользователя или часть имени");
        root.addView(query, params(-1, 60, 0, 16));
        Button search = button("Поиск");
        root.addView(search, params(-1, 52, 0, 12));
        LinearLayout results = new LinearLayout(this); results.setOrientation(LinearLayout.VERTICAL);
        root.addView(results);
        search.setOnClickListener(v -> new Thread(() -> {
            try {
                String q = URLEncoder.encode(query.getText().toString(), "UTF-8");
                JSONArray arr = request("GET", "/users?q=" + q, null, true).getJSONArray("items");
                runOnUiThread(() -> {
                    results.removeAllViews();
                    for (int i=0; i<arr.length(); i++) {
                        String name = arr.optJSONObject(i).optString("username");
                        Button b = button("@" + name + "   Открыть чат");
                        results.addView(b, params(-1, 52, 0, 8));
                        b.setOnClickListener(x -> openChat(name));
                    }
                    if (arr.length()==0) results.addView(label("Никого не найдено.", 14, MUTED, false));
                });
            } catch (Exception e) { runOnUiThread(() -> toast(e.getMessage())); }
        }).start());
        Button back = button("Назад"); root.addView(back, params(-1, 48, 0, 12));
        back.setOnClickListener(v -> showChats());
    }



    private void openChat(String username) {
        stopPolling();
        chatUser = username;
        lastMessageId = 0;

        if (homeWebView == null) {
            showChats();
            return;
        }

        homeWebView.loadUrl(
            "file:///android_asset/chat.html?u=" +
            android.net.Uri.encode(username)
        );

        poller = new Runnable() {
            @Override
            public void run() {
                if (homeWebView != null) {
                    homeWebView.evaluateJavascript(
                        "Android.loadChatMessages()", null
                    );
                }
                handler.postDelayed(this, 1800);
            }
        };

        handler.postDelayed(poller, 1800);
    }

    private String formatMessageTime(String raw) {
    try {
        SimpleDateFormat input =
        new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",
                java.util.Locale.US);
input.setTimeZone(TimeZone.getTimeZone("UTC"));
Date date = input.parse(raw.substring(0, 19));

        SimpleDateFormat output =
                new SimpleDateFormat("HH:mm",
                        java.util.Locale.getDefault());
        return output.format(date);
    } catch (Exception e) {
        return raw;
    }
}
private void fetchMessages() {
        final String target = chatUser;
        new Thread(() -> {
            try {
                int afterId = lastMessageId;
                JSONArray arr = request("GET",
                        "/messages/" + URLEncoder.encode(target, "UTF-8") +
                        "?after=" + afterId, null, true).getJSONArray("items");

                runOnUiThread(() -> {
                    if (!target.equals(chatUser)) return;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject m = arr.optJSONObject(i);
                        int id = m.optInt("id");

                        if (id <= lastMessageId) continue;
                        lastMessageId = id;

                        boolean mine = myName.equals(m.optString("sender"));

                        LinearLayout bubble = new LinearLayout(this);
bubble.setOrientation(LinearLayout.VERTICAL);
bubble.setPadding(13, 9, 13, 7);

GradientDrawable bubbleBg = new GradientDrawable();
bubbleBg.setColor(mine
        ? Color.rgb(0, 105, 92)
        : Color.rgb(37, 48, 59));
bubbleBg.setCornerRadii(mine
        ? new float[]{18,18,4,4,18,18,18,18}
        : new float[]{4,4,18,18,18,18,18,18});
bubble.setBackground(bubbleBg);

TextView body = label(
        m.optString("body"), 16, Color.WHITE, false);
body.setMaxWidth((int)(getResources()
        .getDisplayMetrics().widthPixels * 0.78f));
bubble.addView(body);

TextView time = label(
        formatMessageTime(m.optString("created_at")), 10,
        Color.rgb(180, 205, 198), false);
time.setGravity(Gravity.RIGHT);
LinearLayout.LayoutParams timeParams =
        new LinearLayout.LayoutParams(-1, -2);
timeParams.topMargin = 4;
bubble.addView(time, timeParams);

LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(-2, -2);
lp.gravity = mine ? Gravity.RIGHT : Gravity.LEFT;
lp.setMargins(mine ? 45 : 0, 4,
        mine ? 0 : 45, 4);

messageList.addView(bubble, lp);
                          chatScroll.post(() ->
                                  chatScroll.fullScroll(View.FOCUS_DOWN));
                    }
                });
            } catch (Exception e) {
                // Повторная проверка выполнится автоматически
            }
        }).start();
    }


    private void sendMessage() {
        String body = messageInput.getText().toString().trim();
        if (body.isEmpty()) return;
        messageInput.setText("");
        new Thread(() -> {
            try {
                JSONObject data = new JSONObject();
                data.put("to_username", chatUser); data.put("body", body);
                request("POST", "/messages", data, true);
                fetchMessages();
            } catch (Exception e) { runOnUiThread(() -> toast("Не отправлено: " + e.getMessage())); }
        }).start();
    }

    private void stopPolling() {
        if (poller != null) handler.removeCallbacks(poller);
        poller = null;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
         @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode != 412 || resultCode != RESULT_OK || data == null) {
            return;
        }

        Uri uri = data.getData();
        if (uri == null) return;

        try {
            Bitmap bitmap;

            try (InputStream input = getContentResolver().openInputStream(uri)) {
                bitmap = BitmapFactory.decodeStream(input);
            }

            if (bitmap == null) {
                toast("Не удалось открыть фотографию");
                return;
            }

            int maxSize = 1024;
            float scale = Math.min(
                1f,
                (float) maxSize / Math.max(bitmap.getWidth(), bitmap.getHeight())
            );

            if (scale < 1f) {
                Bitmap resized = Bitmap.createScaledBitmap(
                    bitmap,
                    Math.round(bitmap.getWidth() * scale),
                    Math.round(bitmap.getHeight() * scale),
                    true
                );
                bitmap.recycle();
                bitmap = resized;
            }

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            int quality = 85;

            do {
                output.reset();
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output);
                quality -= 10;
            } while (output.size() > 950 * 1024 && quality >= 35);

            bitmap.recycle();

            if (output.size() > 1024 * 1024) {
                toast("Фото слишком большое");
                return;
            }

            String encoded = Base64.encodeToString(
                output.toByteArray(),
                Base64.NO_WRAP
            );

            String imageData = "data:image/jpeg;base64," + encoded;

            if (homeWebView != null) {
                homeWebView.evaluateJavascript(
                    "window.onAvatarPicked && window.onAvatarPicked("
                        + JSONObject.quote(imageData) + ")",
                    null
                );
            }

        } catch (Exception e) {
            toast("Ошибка фотографии: " + e.getMessage());
        }
    }

    @Override protected void onDestroy() {
        stopPolling();
        super.onDestroy();
    }
}
