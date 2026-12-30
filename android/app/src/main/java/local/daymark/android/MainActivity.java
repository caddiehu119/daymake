package local.daymark.android;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends WebScreen {
    // 本地数据按这个来源存放，改动会让已有记录看起来“丢失”。
    private static final String HOST = "appassets.androidplatform.net";
    private static final String HOME = "https://" + HOST + "/index.html";
    private static final String CSP = "default-src 'none'; script-src 'self' 'unsafe-inline' 'wasm-unsafe-eval' data:; "
            + "worker-src blob:; style-src 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self' data: blob:; "
            + "connect-src 'self' data: blob:; form-action 'none'; base-uri 'none'; frame-src 'none'";
    private static final int PICK_FILES = 1, SAVE_FILE = 2, ASK_CAMERA = 3;
    private static final int MAX_REPLY = 8_000_000;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private ValueCallback<Uri[]> picking;
    private PermissionRequest cameraRequest;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "DaymarkAndroid");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.loadUrl(HOME);
    }

    @Override
    protected void onDestroy() {
        io.shutdown();
        super.onDestroy();
    }

    @Override
    void goBack() {
        web.evaluateJavascript("(()=>{if(typeof sheet!=='undefined'&&sheet.open){sheet.close();return true;}return false;})()",
                closed -> {
                    if ("true".equals(closed)) return;
                    if (web.canGoBack()) web.goBack();
                    else moveTaskToBack(true);
                });
    }

    /** 网页在 680px 以内把导航栏放到底部，与页面样式的断点保持一致。 */
    @Override
    int bottomColor(float widthDp) {
        return widthDp <= 680 ? R.color.rail : R.color.page;
    }

    private void notifyPage(String message) {
        runOnUiThread(() -> {
            if (!isDestroyed()) web.evaluateJavascript("notify(" + JSONObject.quote(message) + ")", null);
        });
    }

    private final class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (!HOST.equals(uri.getHost())) return null;
            String path = uri.getPath() == null ? "" : uri.getPath();
            Map<String, String> headers = new HashMap<>();
            headers.put("X-Content-Type-Options", "nosniff");
            try {
                InputStream file = getAssets().open("web" + path);
                String type = mime(path);
                if ("text/html".equals(type)) headers.put("Content-Security-Policy", CSP);
                return new WebResourceResponse(type, type.startsWith("text/") ? "utf-8" : null, 200, "OK", headers, file);
            } catch (IOException e) {
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers,
                        new ByteArrayInputStream(new byte[0]));
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if ("https".equals(uri.getScheme()) && HOST.equals(uri.getHost())) return false;
            openExternal(uri);
            return true;
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            recreate();
            return true;
        }
    }

    private static String mime(String path) {
        if (path.endsWith(".html")) return "text/html";
        if (path.endsWith(".js")) return "text/javascript";
        if (path.endsWith(".webp")) return "image/webp";
        if (path.endsWith(".png")) return "image/png";
        if (path.endsWith(".mp3")) return "audio/mpeg";
        if (path.endsWith(".m4a")) return "audio/mp4";
        return "application/octet-stream";
    }

    private final class Chrome extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (picking != null) picking.onReceiveValue(null);
            picking = callback;
            List<String> types = new ArrayList<>();
            boolean json = false;
            for (String group : params.getAcceptTypes()) {
                for (String type : group.split(",")) {
                    type = type.trim();
                    if (type.contains("json")) json = true;
                    if (type.contains("/")) types.add(type);
                }
            }
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE);
            // 很多文件管理器不认识 JSON 类型，会把备份显示成灰色，所以不限制。
            if (json || types.isEmpty()) {
                intent.setType("*/*");
            } else if (types.size() == 1) {
                intent.setType(types.get(0));
            } else {
                intent.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
            }
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
            try {
                startActivityForResult(intent, PICK_FILES);
            } catch (ActivityNotFoundException e) {
                picking = null;
                callback.onReceiveValue(null);
                toast("没有可用的文件选择器");
            }
            return true;
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            boolean camera = request.getResources().length == 1
                    && PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(request.getResources()[0]);
            if (!camera || !HOST.equals(request.getOrigin().getHost())) {
                request.deny();
            } else if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                request.grant(request.getResources());
            } else {
                if (cameraRequest != null) cameraRequest.deny();
                cameraRequest = request;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, ASK_CAMERA);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != ASK_CAMERA || cameraRequest == null) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            cameraRequest.grant(cameraRequest.getResources());
        } else {
            cameraRequest.deny();
        }
        cameraRequest = null;
    }

    @Override
    protected void onActivityResult(int code, int result, Intent intent) {
        super.onActivityResult(code, result, intent);
        if (code == PICK_FILES && picking != null) {
            Uri[] files = null;
            if (result == RESULT_OK && intent != null) {
                ClipData clip = intent.getClipData();
                if (clip != null) {
                    files = new Uri[clip.getItemCount()];
                    for (int i = 0; i < files.length; i++) files[i] = clip.getItemAt(i).getUri();
                } else if (intent.getData() != null) {
                    files = new Uri[]{intent.getData()};
                }
            }
            picking.onReceiveValue(files);
            picking = null;
        } else if (code == SAVE_FILE) {
            Uri target = result == RESULT_OK && intent != null ? intent.getData() : null;
            io.execute(() -> finishSave(target));
        }
    }

    /** 内容先落到缓存，这样选择保存位置时应用被系统回收也不会丢。 */
    private File pendingFile() {
        return new File(getCacheDir(), "pending-save");
    }

    private void askWhereToSave(String name, String type, byte[] contents) {
        io.execute(() -> {
            try (OutputStream out = new FileOutputStream(pendingFile())) {
                out.write(contents);
            } catch (IOException e) {
                notifyPage("空间不足，文件未保存。");
                return;
            }
            runOnUiThread(() -> {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType(type)
                            .putExtra(Intent.EXTRA_TITLE, name), SAVE_FILE);
                } catch (ActivityNotFoundException e) {
                    toast("没有可用的文件管理器");
                }
            });
        });
    }

    private void finishSave(Uri target) {
        File pending = pendingFile();
        if (target != null) {
            try (InputStream in = new FileInputStream(pending);
                 OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
                if (out == null) throw new IOException("no stream");
                copy(in, out, Integer.MAX_VALUE);
                out.flush();
                notifyPage("文件已保存");
            } catch (IOException | RuntimeException e) {
                notifyPage("保存失败，请换一个位置再试。");
            }
        }
        pending.delete();
    }

    private static void copy(InputStream in, OutputStream out, int limit) throws IOException {
        byte[] buffer = new byte[16384];
        int total = 0;
        for (int n; (n = in.read(buffer)) > 0; ) {
            total += n;
            if (total > limit) throw new IOException("too large");
            out.write(buffer, 0, n);
        }
    }

    /** 方法名和参数由网页代码约定，不能随意改。 */
    private final class Bridge {
        @JavascriptInterface
        public void saveBackup(String name, String contents) {
            askWhereToSave(name, "application/json", contents.getBytes(StandardCharsets.UTF_8));
        }

        @JavascriptInterface
        public void saveHealthImage(String name, String base64) {
            askWhereToSave(name, "image/png", Base64.decode(base64, Base64.DEFAULT));
        }

        @JavascriptInterface
        public void saveFile(String name, String type, String base64) {
            askWhereToSave(name, type, Base64.decode(base64, Base64.DEFAULT));
        }

        @JavascriptInterface
        public void setOrientation(String mode) {
            int value = "portrait".equals(mode) ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    : "landscape".equals(mode) ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
            runOnUiThread(() -> setRequestedOrientation(value));
        }

        @JavascriptInterface
        public boolean openStudy(String address) {
            Uri uri = Uri.parse(address);
            if (!Lan.isStudyUrl(uri)) return false;
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, StudyActivity.class).setData(uri)));
            return true;
        }

        @JavascriptInterface
        public void keepAwake(boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        @JavascriptInterface
        public void shareText(String text) {
            runOnUiThread(() -> startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)));
        }

        @JavascriptInterface
        public void syncExchange(String id, String address, String ticket, String body) {
            io.execute(() -> {
                int status = 0;
                String reply;
                try {
                    if (!Lan.isEndpoint(address) || !ticket.matches("[a-f0-9]{48}")) throw new IOException("bad pair");
                    HttpURLConnection http = (HttpURLConnection)
                            new URL("http://" + address + "/exchange").openConnection(Proxy.NO_PROXY);
                    try {
                        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                        http.setConnectTimeout(5000);
                        http.setReadTimeout(10000);
                        http.setInstanceFollowRedirects(false);
                        http.setRequestMethod("POST");
                        http.setDoOutput(true);
                        http.setFixedLengthStreamingMode(bytes.length);
                        http.setRequestProperty("Content-Type", "application/json");
                        http.setRequestProperty("Authorization", "Bearer " + ticket);
                        try (OutputStream out = http.getOutputStream()) {
                            out.write(bytes);
                        }
                        status = http.getResponseCode();
                        ByteArrayOutputStream received = new ByteArrayOutputStream();
                        try (InputStream in = status >= 400 ? http.getErrorStream() : http.getInputStream()) {
                            if (in != null) copy(in, received, MAX_REPLY);
                        }
                        reply = received.toString("UTF-8");
                    } finally {
                        http.disconnect();
                    }
                } catch (IOException | RuntimeException e) {
                    status = 0;
                    reply = "{\"error\":\"连不上电脑。请确认在同一 Wi-Fi，且配对码未过期。\"}";
                }
                String call = "resolveDaymarkSync(" + JSONObject.quote(id) + "," + status + "," + JSONObject.quote(reply) + ")";
                runOnUiThread(() -> {
                    if (!isDestroyed()) web.evaluateJavascript(call, null);
                });
            });
        }
    }
}
