package ru.moyspisok.app;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;
import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.media.MediaRecorder;
import java.io.File;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebChromeClient;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.JavascriptInterface;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.ClipData;
import android.content.ClipboardManager;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import org.json.JSONArray;
import org.json.JSONObject;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanner;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import java.util.HashSet;

public class MainActivity extends Activity {
    private WebView web;
    private String pendingBackup = "{}";
    private PermissionRequest pendingWebPermission;
    private MediaRecorder audioRecorder;
    private File audioFile;
    private boolean waitingForAudioPermission = false;
    private ValueCallback<Uri[]> pendingFileChooser;
    private static final int REQUEST_IMAGE_PICKER = 21;
    private static final String UPDATE_MANIFEST_URL = "https://raw.githubusercontent.com/shellest6/moy-spisok/main/update.json";
    private static final String DEFAULT_UPDATE_URL = "https://github.com/shellest6/moy-spisok/releases/latest";
    private boolean updateDialogVisible = false;

    private void checkForcedUpdate() {
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(UPDATE_MANIFEST_URL).openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(4500);
                connection.setReadTimeout(4500);
                connection.setUseCaches(false);
                connection.setRequestProperty("Cache-Control", "no-cache");
                connection.setRequestProperty("User-Agent", "MoySpisok-Android/2.0.2");
                if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return;
                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) body.append(line);
                }
                JSONObject policy = new JSONObject(body.toString());
                int minVersion = policy.optInt("minSupportedVersionCode", 0);
                int installedVersion = (int) getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode();
                String updateUrl = policy.optString("updateUrl", DEFAULT_UPDATE_URL);
                String releaseNotes = policy.optString("releaseNotes", "Исправления ошибок и улучшения приложения.");
                if (minVersion > installedVersion && updateUrl.startsWith("https://")) {
                    runOnUiThread(() -> showForcedUpdateDialog(updateUrl, releaseNotes));
                }
            } catch (Exception ignored) {
                // A temporary network or manifest error must not lock users out.
            } finally {
                if (connection != null) connection.disconnect();
            }
        }, "moy-spisok-update-check").start();
    }

    private void showForcedUpdateDialog(String updateUrl, String releaseNotes) {
        if (isFinishing() || updateDialogVisible) return;
        updateDialogVisible = true;
        new AlertDialog.Builder(this)
                .setTitle("Требуется обновление")
                .setMessage("Эта версия приложения больше не поддерживается. Установи обновление, чтобы продолжить.\n\n" + releaseNotes)
                .setCancelable(false)
                .setPositiveButton("Обновить", (dialog, which) -> {
                    updateDialogVisible = false;
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(updateUrl));
                        startActivity(intent);
                    } catch (Exception e) {
                        Toast.makeText(this, "Не удалось открыть страницу обновления", Toast.LENGTH_LONG).show();
                        showForcedUpdateDialog(updateUrl, releaseNotes);
                    }
                })
                .show();
    }

    private void startNativeBarcodeScanner() {
        GmsBarcodeScannerOptions options = new GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E, Barcode.FORMAT_CODE_128)
                .enableAutoZoom()
                .build();
        GmsBarcodeScanner scanner = GmsBarcodeScanning.getClient(this, options);
        scanner.startScan()
                .addOnSuccessListener(barcode -> {
                    String value = barcode.getRawValue();
                    if (value != null && web != null) web.evaluateJavascript("window.handleScannedBarcode && window.handleScannedBarcode(" + JSONObject.quote(value) + ")", null);
                })
                .addOnCanceledListener(() -> { })
                .addOnFailureListener(error -> Toast.makeText(this, "Не удалось открыть сканер. Можно ввести штрихкод вручную.", Toast.LENGTH_LONG).show());
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xffffffff);
        getWindow().setNavigationBarColor(0xffffffff);
        getWindow().getDecorView().setSystemUiVisibility(0x00002000 | 0x00000010);
        web = new WebView(this);
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);
        web.setBackgroundColor(0xffffffff);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(true);
        web.getSettings().setAllowContentAccess(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest request) { request.deny(); }
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (pendingFileChooser != null) pendingFileChooser.onReceiveValue(null);
                pendingFileChooser = callback;
                try {
                    Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType("image/*");
                    startActivityForResult(Intent.createChooser(pick, "Выбрать фотографию"), REQUEST_IMAGE_PICKER);
                    return true;
                } catch (Exception e) {
                    pendingFileChooser = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(MainActivity.this, "Не удалось открыть выбор фотографий", Toast.LENGTH_LONG).show();
                    return false;
                }
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        checkForcedUpdate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(new NotificationChannel("moy_notes_reminders", "Напоминания", NotificationManager.IMPORTANCE_HIGH));
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 12);
    }
    private void beginNativeAudioRecording() {
        try {
            File dir = new File(getFilesDir(), "voice-notes");
            if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("Cannot create audio directory");
            audioFile = new File(dir, "voice-" + System.currentTimeMillis() + ".m4a");
            if (Build.VERSION.SDK_INT >= 31) audioRecorder = new MediaRecorder(this); else audioRecorder = new MediaRecorder();
            audioRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            audioRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            audioRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            audioRecorder.setAudioEncodingBitRate(96000);
            audioRecorder.setAudioSamplingRate(44100);
            audioRecorder.setOutputFile(audioFile.getAbsolutePath());
            audioRecorder.prepare();
            audioRecorder.start();
            if (web != null) web.evaluateJavascript("window.onNativeAudioStarted && window.onNativeAudioStarted()", null);
        } catch (Exception e) {
            releaseAudioRecorder();
            Toast.makeText(this, "Не удалось начать запись: " + e.getMessage(), Toast.LENGTH_LONG).show();
            if (web != null) web.evaluateJavascript("window.onNativeAudioError && window.onNativeAudioError('Не удалось начать запись. Проверь микрофон.')", null);
        }
    }
    private void finishNativeAudioRecording() {
        if (audioRecorder == null) return;
        try {
            audioRecorder.stop();
            audioRecorder.reset();
            audioRecorder.release();
            audioRecorder = null;
            if (audioFile == null || !audioFile.exists() || audioFile.length() == 0) throw new java.io.IOException("Empty audio file");
            String uri = Uri.fromFile(audioFile).toString();
            if (web != null) web.evaluateJavascript("window.onNativeAudioReady && window.onNativeAudioReady(" + JSONObject.quote(uri) + ")", null);
        } catch (Exception e) {
            Toast.makeText(this, "Запись слишком короткая или не удалась", Toast.LENGTH_LONG).show();
            if (web != null) web.evaluateJavascript("window.onNativeAudioError && window.onNativeAudioError('Не удалось сохранить запись. Попробуй ещё раз.')", null);
            releaseAudioRecorder();
            if (audioFile != null) audioFile.delete();
        }
    }
    private void releaseAudioRecorder() {
        if (audioRecorder != null) { try { audioRecorder.reset(); } catch (Exception ignored) {} try { audioRecorder.release(); } catch (Exception ignored) {} audioRecorder = null; }
    }
    public class Bridge {
        @JavascriptInterface public String loadState() {
            return getSharedPreferences("moy_shopping_state", MODE_PRIVATE).getString("state", null);
        }
        @JavascriptInterface public void saveState(String json) {
            if (json == null || json.length() > 2_000_000) return;
            getSharedPreferences("moy_shopping_state", MODE_PRIVATE).edit().putString("state", json).commit();
        }
        @JavascriptInterface public void startBarcodeScanner() { runOnUiThread(() -> startNativeBarcodeScanner()); }
        @JavascriptInterface public void searchProducts(String query, String target) {
            final String q = query == null ? "" : query.trim();
            final String resultTarget = target == null ? "catalog" : target;
            if (q.length() < 2) return;
            new Thread(() -> {
                JSONArray combined = new JSONArray();
                HashSet<String> seen = new HashSet<>();
                String[] hosts = {"world.openfoodfacts.net", "world.openproductsfacts.org", "world.openbeautyfacts.org"};
                String[] kinds = {"Продукты питания", "Товары", "Косметика и гигиена"};
                java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(hosts.length);
                for (int i = 0; i < hosts.length; i++) {
                    final int sourceIndex = i;
                    new Thread(() -> {
                        HttpURLConnection conn = null;
                        try {
                            String encoded = URLEncoder.encode(q, "UTF-8");
                            URL url = new URL("https://" + hosts[sourceIndex] + "/cgi/search.pl?search_terms=" + encoded + "&json=1&page_size=8&fields=product_name,brands,code,image_front_small_url,categories_tags");
                            conn = (HttpURLConnection) url.openConnection();
                            conn.setRequestMethod("GET");
                            conn.setConnectTimeout(3500);
                            conn.setReadTimeout(4500);
                            conn.setRequestProperty("User-Agent", "MoySpisok/1.1.0 (Android app)");
                            if (conn.getResponseCode() == 200) {
                                StringBuilder body = new StringBuilder();
                                try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                                    String line; while ((line = reader.readLine()) != null) body.append(line);
                                }
                                JSONObject response = new JSONObject(body.toString());
                                JSONArray products = response.optJSONArray("products");
                                if (products != null) for (int j = 0; j < products.length(); j++) {
                                    JSONObject item = products.optJSONObject(j); if (item == null) continue;
                                    String name = item.optString("product_name", "").trim();
                                    if (name.isEmpty()) continue;
                                    String brand = item.optString("brands", "").trim();
                                    String key = (name + " " + brand).toLowerCase(java.util.Locale.ROOT);
                                    synchronized (seen) {
                                        if (!seen.add(key)) continue;
                                        JSONObject out = new JSONObject();
                                        out.put("name", name); out.put("brand", brand);
                                        out.put("image", item.optString("image_front_small_url", ""));
                                        out.put("code", item.optString("code", ""));
                                        out.put("source", kinds[sourceIndex]);
                                        combined.put(out);
                                    }
                                }
                            }
                        } catch (Exception ignored) { }
                        finally { if (conn != null) conn.disconnect(); latch.countDown(); }
                    }).start();
                }
                try { latch.await(8, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                String payload = combined.toString();
                runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.onProductSearch && window.onProductSearch(" + JSONObject.quote(resultTarget) + ", " + JSONObject.quote(q) + ", JSON.parse(" + JSONObject.quote(payload) + "))", null); });
            }).start();
        }
        @JavascriptInterface public void lookupBarcode(String code) {
            final String barcode = code == null ? "" : code.trim();
            if (!barcode.matches("\\d{8,14}")) return;
            new Thread(() -> {
                JSONArray products = new JSONArray();
                HttpURLConnection conn = null;
                try {
                    URL url = new URL("https://world.openfoodfacts.net/api/v2/product/" + barcode + ".json?fields=product_name,brands,code,image_front_small_url,categories_tags");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(5000); conn.setReadTimeout(5000);
                    conn.setRequestProperty("User-Agent", "MoySpisok/1.1.0 (Android app)");
                    if (conn.getResponseCode() == 200) {
                        StringBuilder body = new StringBuilder();
                        try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                            String line; while ((line = reader.readLine()) != null) body.append(line);
                        }
                        JSONObject response = new JSONObject(body.toString());
                        JSONObject item = response.optJSONObject("product");
                        if (response.optInt("status", 0) == 1 && item != null && !item.optString("product_name", "").trim().isEmpty()) {
                            JSONObject out = new JSONObject();
                            out.put("name", item.optString("product_name", ""));
                            out.put("brand", item.optString("brands", ""));
                            out.put("image", item.optString("image_front_small_url", ""));
                            out.put("code", item.optString("code", barcode));
                            out.put("source", "Точное совпадение по штрихкоду");
                            products.put(out);
                        }
                    }
                } catch (Exception ignored) { }
                finally { if (conn != null) conn.disconnect(); }
                String payload = products.toString();
                runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.onProductSearch && window.onProductSearch('scanner', " + JSONObject.quote(barcode) + ", JSON.parse(" + JSONObject.quote(payload) + "))", null); });
            }).start();
        }
        @JavascriptInterface public void startAudioRecording() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    waitingForAudioPermission = true;
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 13);
                    return;
                }
                beginNativeAudioRecording();
            });
        }
        @JavascriptInterface public void stopAudioRecording() {
            runOnUiThread(() -> finishNativeAudioRecording());
        }
        @JavascriptInterface public void scheduleReminder(String id, String title, String when, String repeat) {
            try {
                long at = Long.parseLong(when);
                if (at <= System.currentTimeMillis()) return;
                Intent intent = new Intent(MainActivity.this, ReminderReceiver.class);
                intent.putExtra("title", title);
                intent.putExtra("noteId", id);
                intent.putExtra("repeat", repeat == null ? "none" : repeat);
                int request = id.hashCode();
                PendingIntent pi = PendingIntent.getBroadcast(MainActivity.this, request, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
                if (am != null) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Напоминание установлено", Toast.LENGTH_SHORT).show());
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(MainActivity.this, "Не удалось установить напоминание", Toast.LENGTH_SHORT).show()); }
        }
        @JavascriptInterface public void cancelReminder(String id) {
            try {
                Intent intent = new Intent(MainActivity.this, ReminderReceiver.class);
                PendingIntent pi = PendingIntent.getBroadcast(MainActivity.this, id.hashCode(), intent, PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
                if (pi != null) { AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE); if (am != null) am.cancel(pi); pi.cancel(); }
            } catch (Exception ignored) { }
        }
        @JavascriptInterface public void importBackup() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("application/json");
                try { startActivityForResult(i, 11); } catch (Exception e) { Toast.makeText(MainActivity.this, "Не удалось открыть файл", Toast.LENGTH_SHORT).show(); }
            });
        }
        @JavascriptInterface public void copyText(String value) {
            runOnUiThread(() -> {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("Реквизиты СБП", value));
                Toast.makeText(MainActivity.this, "Номер СБП скопирован", Toast.LENGTH_SHORT).show();
            });
        }
        @JavascriptInterface public void shareText(String text) {
            runOnUiThread(() -> { Intent i = new Intent(Intent.ACTION_SEND); i.setType("text/plain"); i.putExtra(Intent.EXTRA_TEXT, text); startActivity(Intent.createChooser(i, "Поделиться списком")); });
        }
        @JavascriptInterface public void exportBackup(String json) {
            runOnUiThread(() -> { try { Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("application/json"); i.putExtra(Intent.EXTRA_TITLE, "moy-spisok-backup.json"); pendingBackup=json; startActivityForResult(i, 10); } catch(Exception e) { Toast.makeText(MainActivity.this,"Не удалось создать копию",Toast.LENGTH_SHORT).show(); } });
        }
        @JavascriptInterface public void openSupportLink(String url) {
            runOnUiThread(() -> { if (url != null && url.startsWith("https://")) { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch(Exception e) { Toast.makeText(MainActivity.this,"Не удалось открыть ссылку",Toast.LENGTH_SHORT).show(); } } });
        }
    }
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 13 && waitingForAudioPermission) {
            waitingForAudioPermission = false;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) beginNativeAudioRecording();
            else if (web != null) web.evaluateJavascript("window.onNativeAudioError && window.onNativeAudioError('Нет разрешения на использование микрофона.')", null);
        }
    }
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if (requestCode == REQUEST_IMAGE_PICKER) {
            if (pendingFileChooser != null) {
                Uri[] result = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
                pendingFileChooser.onReceiveValue(result);
                pendingFileChooser = null;
            }
            return;
        }
        if(requestCode==10 && resultCode==RESULT_OK && data!=null && data.getData()!=null) {
            try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData())) { if(out!=null) { out.write(pendingBackup.getBytes(java.nio.charset.StandardCharsets.UTF_8)); Toast.makeText(this,"Резервная копия сохранена",Toast.LENGTH_SHORT).show(); } }
            catch(Exception e) { Toast.makeText(this,"Ошибка сохранения копии",Toast.LENGTH_SHORT).show(); }
        }
        if(requestCode==11 && resultCode==RESULT_OK && data!=null && data.getData()!=null) {
            try(java.io.InputStream in=getContentResolver().openInputStream(data.getData()); java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()) {
                if(in!=null){ byte[] buf=new byte[8192]; int n; while((n=in.read(buf))>0) out.write(buf,0,n); String json=out.toString("UTF-8"); if(web!=null) web.evaluateJavascript("window.importBackupData && window.importBackupData("+JSONObject.quote(json)+")",null); }
            } catch(Exception e) { Toast.makeText(this,"Ошибка чтения копии",Toast.LENGTH_SHORT).show(); }
        }
    }
    @Override protected void onDestroy() { if (pendingFileChooser != null) { pendingFileChooser.onReceiveValue(null); pendingFileChooser = null; } releaseAudioRecorder(); super.onDestroy(); }
    @Override public void onBackPressed() { if(web!=null && web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}