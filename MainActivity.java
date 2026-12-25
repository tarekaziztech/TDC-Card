package com.tarek.tdccardmaker;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.MimeTypeMap;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class MainActivity extends Activity {

    private static final String START_URL = "file:///android_asset/www/index.html";
    private static final String DOWNLOAD_FOLDER = "TDC Document";
    private static final int REQ_PERMISSIONS = 1001;
    private static final int REQ_FILE_CHOOSER = 1002;

    private WebView webView;
    private ProgressBar progressBar;
    private LinearLayout nidBottomBar;
    private Button btnNidDownload;
    private AlertDialog exitDialog;

    private volatile String currentPageUrl = START_URL;

    private ValueCallback<Uri[]> filePathCallback;
    private WebChromeClient.FileChooserParams pendingChooserParams;
    private Uri cameraOutputUri;
    private PermissionRequest pendingWebPermission;

    private final Map<String, PendingDownload> pendingDownloads = new HashMap<>();

    private static class PendingDownload {
        String fileName;
        String mimeType;
        File tempFile;
        FileOutputStream out;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        webView = new WebView(this);
        root.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(3)));

        // শুধু NID.html পেজে নিচে পিনড Native Download Bar
        nidBottomBar = new LinearLayout(this);
        nidBottomBar.setOrientation(LinearLayout.HORIZONTAL);
        nidBottomBar.setGravity(Gravity.CENTER);
        nidBottomBar.setPadding(dp(12), dp(8), dp(12), dp(8));
        nidBottomBar.setBackgroundColor(Color.parseColor("#F5FFFFFF"));
        nidBottomBar.setVisibility(View.GONE);

        btnNidDownload = new Button(this);
        btnNidDownload.setText("Download PDF (Vector)");
        btnNidDownload.setTextColor(Color.WHITE);
        btnNidDownload.setTextSize(14);
        btnNidDownload.setBackground(createDrawable("#1769aa", null, 8));
        btnNidDownload.setOnClickListener(v -> triggerNidVectorPrint());

        nidBottomBar.addView(btnNidDownload, new LinearLayout.LayoutParams(0, dp(44), 1f));

        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        root.addView(nidBottomBar, barParams);

        setContentView(root);

        setupWebView();
        requestAppPermissions();

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        }
        if (webView.getUrl() == null) {
            currentPageUrl = START_URL;
            webView.loadUrl(START_URL);
        }
        updateNidBarVisibility(currentPageUrl);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        if (exitDialog != null && exitDialog.isShowing()) exitDialog.dismiss();
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private boolean isNidPage(String url) {
        if (url == null) return false;
        String clean = url;
        int hash = clean.indexOf('#');
        if (hash >= 0) clean = clean.substring(0, hash);
        int query = clean.indexOf('?');
        if (query >= 0) clean = clean.substring(0, query);
        return clean.toLowerCase(Locale.US).endsWith("/nid.html");
    }

    private void updateNidBarVisibility(String url) {
        boolean show = isNidPage(url);
        if (nidBottomBar != null) {
            nidBottomBar.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (webView != null) {
            int bottomPad = show ? dp(62) : 0;
            webView.setPadding(0, 0, 0, bottomPad);
            webView.setClipToPadding(false);
        }
    }

    private void triggerNidVectorPrint() {
        if (webView == null) return;
        try {
            webView.evaluateJavascript(
                    "(function(){var el=document.getElementById('IdNo');return el?el.innerText:'';})()",
                    value -> {
                        String raw = value == null ? "" : value.replace("\"", "");
                        String safeId = raw.replaceAll("[^a-zA-Z0-9_-]", "");
                        if (safeId.isEmpty()) safeId = "unknown";
                        startVectorPrintJob("nid-" + safeId);
                    });
        } catch (Throwable t) {
            startVectorPrintJob("nid-card");
        }
    }

    private void startVectorPrintJob(final String jobName) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            toast("PDF Print requires Android 5.0+");
            return;
        }
        runOnUiThread(() -> {
            try {
                if (isFinishing() || isDestroyed() || webView == null) return;
                PrintManager printManager = (PrintManager) getSystemService(PRINT_SERVICE);
                if (printManager == null) {
                    toast("Print service unavailable");
                    return;
                }
                String safeJob = (jobName == null || jobName.trim().isEmpty()) ? "nid-card" : jobName.trim();
                PrintDocumentAdapter adapter = webView.createPrintDocumentAdapter(safeJob);

                PrintAttributes attrs = new PrintAttributes.Builder()
                        .setMediaSize(PrintAttributes.MediaSize.ISO_A4.asPotrait())
                        .setResolution(new PrintAttributes.Resolution("vector", "Vector", 300, 300))
                        .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                        .build();

                printManager.print(safeJob, adapter, attrs);
            } catch (Throwable t) {
                toast("Print error: " + t.getMessage());
            }
        });
    }


    private void setupWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setLoadsImagesAutomatically(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(true);

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new DownloadBridge(), "TDCAndroid");
        webView.addJavascriptInterface(new DownloadBridge(), "Android");
        webView.setWebViewClient(new AppWebViewClient());
        webView.setWebChromeClient(new AppWebChromeClient());
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                handleDownloadUrl(url, userAgent, contentDisposition, mimeType));
    }

    private class AppWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return handleNavigation(request.getUrl().toString());
        }

        @SuppressWarnings("deprecation")
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleNavigation(url);
        }

        private boolean handleNavigation(String url) {
            if (url == null) return false;
            String lower = url.toLowerCase(Locale.US);
            if (lower.startsWith("file:") || lower.startsWith("http://")
                    || lower.startsWith("https://") || lower.startsWith("about:")) {
                currentPageUrl = url;
                updateNidBarVisibility(url);
                return false;
            }
            if (lower.startsWith("blob:") || lower.startsWith("data:")) {
                handleDownloadUrl(url, null, null, null);
                return true;
            }
            try {
                Intent intent = lower.startsWith("intent:")
                        ? Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                        : new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (Exception e) {
                toast("No app found to open this link");
            }
            return true;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            super.onPageStarted(view, url, favicon);
            if (url != null) {
                currentPageUrl = url;
                updateNidBarVisibility(url);
            }
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            if (url != null) {
                currentPageUrl = url;
                updateNidBarVisibility(url);
            }
            progressBar.setVisibility(View.GONE);
            if (url != null && url.startsWith("file:")) {
                view.evaluateJavascript(DOWNLOAD_HOOK_JS, null);
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request,
                                    WebResourceError error) {
            super.onReceivedError(view, request, error);
            if (request.isForMainFrame()) {
                progressBar.setVisibility(View.GONE);
            }
        }
    }

    private class AppWebChromeClient extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            progressBar.setProgress(newProgress);
            progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
        }

        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog,
                                      boolean isUserGesture, android.os.Message resultMsg) {
            WebView.HitTestResult result = view.getHitTestResult();
            String url = result != null ? result.getExtra() : null;
            if (url != null) {
                currentPageUrl = url;
                updateNidBarVisibility(url);
                view.loadUrl(url);
                return true;
            }
            WebView newWebView = new WebView(MainActivity.this);
            newWebView.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                    String nextUrl = req.getUrl().toString();
                    currentPageUrl = nextUrl;
                    updateNidBarVisibility(nextUrl);
                    webView.loadUrl(nextUrl);
                    return true;
                }
            });
            WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
            transport.setWebView(newWebView);
            resultMsg.sendToTarget();
            return true;
        }

        @Override
        public boolean onJsAlert(WebView view, String url, String message, final JsResult result) {
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle("TDC Card Maker")
                    .setMessage(message)
                    .setPositiveButton("OK", (d, w) -> result.confirm())
                    .setOnCancelListener(d -> result.cancel())
                    .show();
            return true;
        }

        @Override
        public boolean onJsConfirm(WebView view, String url, String message, final JsResult result) {
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle("TDC Card Maker")
                    .setMessage(message)
                    .setPositiveButton("OK", (d, w) -> result.confirm())
                    .setNegativeButton("Cancel", (d, w) -> result.cancel())
                    .setOnCancelListener(d -> result.cancel())
                    .show();
            return true;
        }

        @Override
        public boolean onJsPrompt(WebView view, String url, String message,
                                  String defaultValue, final JsPromptResult result) {
            final android.widget.EditText input = new android.widget.EditText(MainActivity.this);
            input.setText(defaultValue);
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle("TDC Card Maker")
                    .setMessage(message)
                    .setView(input)
                    .setPositiveButton("OK", (d, w) -> result.confirm(input.getText().toString()))
                    .setNegativeButton("Cancel", (d, w) -> result.cancel())
                    .setOnCancelListener(d -> result.cancel())
                    .show();
            return true;
        }

        @Override
        public void onPermissionRequest(final PermissionRequest request) {
            if (hasPermission(Manifest.permission.CAMERA)) {
                List<String> granted = new ArrayList<>();
                for (String r : request.getResources()) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) granted.add(r);
                }
                if (granted.isEmpty()) request.deny();
                else request.grant(granted.toArray(new String[0]));
            } else {
                pendingWebPermission = request;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERMISSIONS);
            }
        }

        @Override
        public boolean onShowFileChooser(WebView view,
                                         ValueCallback<Uri[]> callback,
                                         FileChooserParams params) {
            if (filePathCallback != null) {
                filePathCallback.onReceiveValue(null);
            }
            filePathCallback = callback;
            if (!hasPermission(Manifest.permission.CAMERA)) {
                pendingChooserParams = params;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERMISSIONS);
                return true;
            }
            launchFileChooser(params);
            return true;
        }
    }

    @Override
    public void onBackPressed() {
        String url = currentPageUrl;
        if (isIndexPage(url)) {
            showExitDialog();
        } else if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            showExitDialog();
        }
    }

    private boolean isIndexPage(String url) {
        if (url == null) return true;
        String clean = url;
        int hash = clean.indexOf('#');
        if (hash >= 0) clean = clean.substring(0, hash);
        int query = clean.indexOf('?');
        if (query >= 0) clean = clean.substring(0, query);
        return clean.endsWith("/android_asset/www/index.html") || clean.equals(START_URL);
    }

    private void showExitDialog() {
        if (exitDialog != null && exitDialog.isShowing()) return;
        View view = getLayoutInflater().inflate(R.layout.dialog_exit, null);
        exitDialog = new AlertDialog.Builder(this)
                .setView(view)
                .setCancelable(true)
                .create();
        Button btnCancel = view.findViewById(R.id.btn_exit_cancel);
        Button btnExit = view.findViewById(R.id.btn_exit_confirm);
        btnCancel.setOnClickListener(v -> exitDialog.dismiss());
        btnExit.setOnClickListener(v -> {
            exitDialog.dismiss();
            finish();
        });
        exitDialog.show();
        Window window = exitDialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private boolean hasPermission(String permission) {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestAppPermissions() {
        if (Build.VERSION.SDK_INT < 23) return;
        List<String> wanted = new ArrayList<>();
        wanted.add(Manifest.permission.CAMERA);
        if (Build.VERSION.SDK_INT >= 33) {
            wanted.add(Manifest.permission.READ_MEDIA_IMAGES);
            wanted.add(Manifest.permission.READ_MEDIA_VIDEO);
        } else {
            wanted.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        if (Build.VERSION.SDK_INT <= 28) {
            wanted.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        List<String> missing = new ArrayList<>();
        for (String p : wanted) {
            if (!hasPermission(p)) missing.add(p);
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERMISSIONS) return;
        if (pendingChooserParams != null && filePathCallback != null) {
            WebChromeClient.FileChooserParams params = pendingChooserParams;
            pendingChooserParams = null;
            launchFileChooser(params);
        }
        if (pendingWebPermission != null) {
            if (hasPermission(Manifest.permission.CAMERA)) {
                List<String> granted = new ArrayList<>();
                for (String r : pendingWebPermission.getResources()) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) granted.add(r);
                }
                if (granted.isEmpty()) pendingWebPermission.deny();
                else pendingWebPermission.grant(granted.toArray(new String[0]));
            } else {
                pendingWebPermission.deny();
            }
            pendingWebPermission = null;
        }
    }

    private void launchFileChooser(WebChromeClient.FileChooserParams params) {
        cameraOutputUri = null;
        String[] acceptTypes = params.getAcceptTypes();
        List<String> mimeTypes = normalizeMimeTypes(acceptTypes);
        boolean wantsImage = mimeTypes.isEmpty() || containsType(mimeTypes, "image/");
        boolean wantsVideo = mimeTypes.isEmpty() || containsType(mimeTypes, "video/");
        boolean capture = params.isCaptureEnabled();

        Intent contentIntent = new Intent(Intent.ACTION_GET_CONTENT);
        contentIntent.addCategory(Intent.CATEGORY_OPENABLE);
        if (mimeTypes.size() == 1) {
            contentIntent.setType(mimeTypes.get(0));
        } else {
            contentIntent.setType("*/*");
            if (!mimeTypes.isEmpty()) {
                contentIntent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toArray(new String[0]));
            }
        }
        if (params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            contentIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }

        List<Intent> extraIntents = new ArrayList<>();
        if (hasPermission(Manifest.permission.CAMERA)) {
            if (wantsImage) {
                Intent camera = buildCameraIntent(false);
                if (camera != null) extraIntents.add(camera);
            }
            if (wantsVideo && (capture || !wantsImage)) {
                Intent video = buildCameraIntent(true);
                if (video != null) extraIntents.add(video);
            }
        }

        Intent chooser;
        if (capture && extraIntents.size() == 1) {
            chooser = extraIntents.get(0);
        } else {
            chooser = Intent.createChooser(contentIntent, "Choose file");
            if (!extraIntents.isEmpty()) {
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, extraIntents.toArray(new Intent[0]));
            }
        }
        try {
            startActivityForResult(chooser, REQ_FILE_CHOOSER);
        } catch (ActivityNotFoundException e) {
            if (filePathCallback != null) {
                filePathCallback.onReceiveValue(null);
                filePathCallback = null;
            }
            toast("No file picker found");
        }
    }

    private Intent buildCameraIntent(boolean video) {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String name = "TDC_" + stamp + (video ? ".mp4" : ".jpg");
        String mime = video ? "video/mp4" : "image/jpeg";
        Uri uri = createMediaUri(name, mime, video);
        if (uri == null) return null;
        if (cameraOutputUri == null || !video) cameraOutputUri = uri;
        Intent intent = new Intent(video
                ? MediaStore.ACTION_VIDEO_CAPTURE
                : MediaStore.ACTION_IMAGE_CAPTURE);
        intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newUri(getContentResolver(), name, uri));
        return intent;
    }

    private Uri createMediaUri(String name, String mime, boolean video) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        (video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES)
                                + "/TDC Card Maker");
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES),
                        "TDC Card Maker");
                if (!dir.exists()) dir.mkdirs();
                values.put(MediaStore.MediaColumns.DATA, new File(dir, name).getAbsolutePath());
            }
            Uri collection = video
                    ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            return getContentResolver().insert(collection, values);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_FILE_CHOOSER || filePathCallback == null) return;
        Uri[] results = null;
        if (resultCode == RESULT_OK) {
            if (data != null && data.getClipData() != null) {
                ClipData clip = data.getClipData();
                results = new Uri[clip.getItemCount()];
                for (int i = 0; i < clip.getItemCount(); i++) {
                    results[i] = clip.getItemAt(i).getUri();
                }
            } else if (data != null && data.getData() != null) {
                results = new Uri[]{data.getData()};
            } else if (cameraOutputUri != null && mediaHasContent(cameraOutputUri)) {
                results = new Uri[]{cameraOutputUri};
            }
        }
        if (results == null && cameraOutputUri != null && !mediaHasContent(cameraOutputUri)) {
            try { getContentResolver().delete(cameraOutputUri, null, null); }
            catch (Exception ignored) { }
        }
        filePathCallback.onReceiveValue(results);
        filePathCallback = null;
        cameraOutputUri = null;
    }

    private boolean mediaHasContent(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri,
                    new String[]{MediaStore.MediaColumns.SIZE}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(0) > 0;
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in != null) {
                boolean has = in.read() != -1;
                in.close();
                return has;
            }
        } catch (Exception ignored) { }
        return false;
    }

    private List<String> normalizeMimeTypes(String[] acceptTypes) {
        List<String> result = new ArrayList<>();
        if (acceptTypes == null) return result;
        for (String raw : acceptTypes) {
            if (raw == null) continue;
            for (String part : raw.split(",")) {
                String type = part.trim().toLowerCase(Locale.US);
                if (type.isEmpty() || type.equals("*/*")) continue;
                if (type.startsWith(".")) {
                    String mime = MimeTypeMap.getSingleton()
                            .getMimeTypeFromExtension(type.substring(1));
                    if (mime != null && !result.contains(mime)) result.add(mime);
                } else if (type.contains("/") && !result.contains(type)) {
                    result.add(type);
                }
            }
        }
        return result;
    }

    private boolean containsType(List<String> mimeTypes, String prefix) {
        for (String m : mimeTypes) {
            if (m.startsWith(prefix)) return true;
        }
        return false;
    }

    private static final String DOWNLOAD_HOOK_JS =
            "(function(){"
                    + "if(window.__tdcDownloadHook)return;window.__tdcDownloadHook=true;"
                    + "function extFor(mime){var map={'image/png':'png','image/jpeg':'jpg','image/webp':'webp','image/gif':'gif','application/pdf':'pdf','text/plain':'txt','text/html':'html','application/zip':'zip'};return map[mime]||'bin';}"
                    + "function saveBlob(blob,name){"
                    + "  if(!name){name='download.'+extFor(blob.type);}"
                    + "  var reader=new FileReader();"
                    + "  reader.onloadend=function(){"
                    + "    var dataUrl=reader.result||'';var comma=dataUrl.indexOf(',');"
                    + "    var b64=comma>=0?dataUrl.substring(comma+1):'';"
                    + "    var id=TDCAndroid.beginDownload(name,blob.type||'application/octet-stream');"
                    + "    if(!id)return;"
                    + "    var size=180000;"
                    + "    for(var i=0;i<b64.length;i+=size){TDCAndroid.appendChunk(id,b64.substring(i,i+size));}"
                    + "    TDCAndroid.finishDownload(id);"
                    + "  };"
                    + "  reader.readAsDataURL(blob);"
                    + "}"
                    + "function saveUrl(url,name){"
                    + "  fetch(url).then(function(r){return r.blob();})"
                    + "  .then(function(blob){saveBlob(blob,name);})"
                    + "  .catch(function(e){TDCAndroid.downloadFailed(String(e));});"
                    + "}"
                    + "document.addEventListener('click',function(e){"
                    + "  var el=e.target;"
                    + "  var a=(el&&el.closest)?el.closest('a'):null;"
                    + "  if(!a||!a.href)return;"
                    + "  var href=a.href;"
                    + "  var isBlob=href.indexOf('blob:')===0;"
                    + "  var isData=href.indexOf('data:')===0;"
                    + "  if(!isBlob&&!isData)return;"
                    + "  e.preventDefault();e.stopPropagation();"
                    + "  saveUrl(href,a.getAttribute('download')||'');"
                    + "},true);"
                    + "var originalOpen=window.open;"
                    + "window.open=function(url){"
                    + "  if(url&&(String(url).indexOf('blob:')===0||String(url).indexOf('data:')===0)){"
                    + "    saveUrl(String(url),'');return null;}"
                    + "  return originalOpen.apply(window,arguments);"
                    + "};"
                    + "})();";

    public class DownloadBridge {
        @JavascriptInterface
        public void printVectorPdf(final String jobName, final int widthMils, final int heightMils) {
            if (!isLocalPage()) return;
            startVectorPrintJob(jobName);
        }

        @JavascriptInterface
        public void savePdf(String base64Data, String fileName) {
            if (!isLocalPage()) return;
            try {
                if (base64Data == null || base64Data.isEmpty()) {
                    downloadFailed("Empty PDF data");
                    return;
                }
                int comma = base64Data.indexOf(',');
                String cleanBase64 = comma >= 0 ? base64Data.substring(comma + 1) : base64Data;
                byte[] pdfBytes = Base64.decode(cleanBase64, Base64.DEFAULT);
                String safeName = sanitizeFileName(
                        (fileName == null || fileName.trim().isEmpty()) ? "nid.pdf" : fileName,
                        "application/pdf");
                if (!safeName.toLowerCase(Locale.US).endsWith(".pdf")) {
                    safeName += ".pdf";
                }
                promptDownloadConfirmation(pdfBytes, null, safeName, "application/pdf");
            } catch (Throwable t) {
                downloadFailed(t.getMessage() != null ? t.getMessage() : t.toString());
            }
        }

        @JavascriptInterface
        public String beginDownload(String fileName, String mimeType) {
            if (!isLocalPage()) return "";
            try {
                PendingDownload pending = new PendingDownload();
                pending.fileName = sanitizeFileName(fileName, mimeType);
                pending.mimeType = mimeType;
                pending.tempFile = File.createTempFile("tdc_dl_", ".tmp", getCacheDir());
                pending.out = new FileOutputStream(pending.tempFile);
                String id = UUID.randomUUID().toString();
                synchronized (pendingDownloads) {
                    pendingDownloads.put(id, pending);
                }
                return id;
            } catch (Throwable t) {
                downloadFailed(t.getMessage());
                return "";
            }
        }

        @JavascriptInterface
        public void appendChunk(String id, String base64Chunk) {
            PendingDownload pending;
            synchronized (pendingDownloads) {
                pending = pendingDownloads.get(id);
            }
            if (pending == null || base64Chunk == null) return;
            try {
                pending.out.write(Base64.decode(base64Chunk, Base64.DEFAULT));
            } catch (Throwable t) {
                cancelDownload(id);
                downloadFailed(t.getMessage());
            }
        }

        @JavascriptInterface
        public void finishDownload(String id) {
            PendingDownload pending;
            synchronized (pendingDownloads) {
                pending = pendingDownloads.remove(id);
            }
            if (pending == null) return;
            try {
                pending.out.close();
                promptDownloadConfirmation(null, pending.tempFile, pending.fileName, pending.mimeType);
            } catch (Throwable t) {
                downloadFailed(t.getMessage());
            }
        }

        @JavascriptInterface
        public void cancelDownload(String id) {
            PendingDownload pending;
            synchronized (pendingDownloads) {
                pending = pendingDownloads.remove(id);
            }
            if (pending == null) return;
            try { pending.out.close(); } catch (Exception ignored) { }
            //noinspection ResultOfMethodCallIgnored
            pending.tempFile.delete();
        }

        @JavascriptInterface
        public void downloadFailed(final String message) {
            runOnUiThread(() -> toast("Download failed" + (message != null ? ": " + message : "")));
        }

        private boolean isLocalPage() {
            String url = currentPageUrl;
            return url != null && url.startsWith("file:");
        }
    }

    private void handleDownloadUrl(final String url, final String userAgent,
                                   String contentDisposition, final String mimeType) {
        if (url == null) return;
        try {
            if (url.startsWith("data:")) {
                String name = sanitizeFileName(
                        URLUtil.guessFileName(url, contentDisposition, mimeType), mimeType);
                byte[] data = decodeDataUrl(url);
                promptDownloadConfirmation(data, null, name, mimeTypeFromDataUrl(url, mimeType));
            } else if (url.startsWith("blob:")) {
                String name = sanitizeFileName(
                        URLUtil.guessFileName(url, contentDisposition, mimeType), mimeType);
                String js = "(function(){fetch('" + url.replace("'", "\\'") + "')"
                        + ".then(function(r){return r.blob();})"
                        + ".then(function(blob){var reader=new FileReader();"
                        + "reader.onloadend=function(){var d=reader.result||'';"
                        + "var b64=d.substring(d.indexOf(',')+1);"
                        + "var id=TDCAndroid.beginDownload('" + name.replace("'", "\\'")
                        + "',blob.type||'application/octet-stream');"
                        + "for(var i=0;i<b64.length;i+=180000){"
                        + "TDCAndroid.appendChunk(id,b64.substring(i,i+180000));}"
                        + "TDCAndroid.finishDownload(id);};"
                        + "reader.readAsDataURL(blob);})"
                        + ".catch(function(e){TDCAndroid.downloadFailed(String(e));});})();";
                webView.evaluateJavascript(js, null);
            } else if (url.startsWith("http://") || url.startsWith("https://")) {
                final String name = sanitizeFileName(
                        URLUtil.guessFileName(url, contentDisposition, mimeType), mimeType);
                toast("Downloading " + name + " ...");
                new Thread(() -> downloadHttp(url, userAgent, name, mimeType)).start();
            }
        } catch (Exception e) {
            toast("Download failed: " + e.getMessage());
        }
    }

    private void downloadHttp(String url, String userAgent, String name, String mimeType) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(60000);
            if (userAgent != null) conn.setRequestProperty("User-Agent", userAgent);
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) conn.setRequestProperty("Cookie", cookie);
            conn.connect();
            String finalName = name;
            String disposition = conn.getHeaderField("Content-Disposition");
            if (disposition != null) {
                String guessed = URLUtil.guessFileName(url, disposition, mimeType);
                if (guessed != null && !guessed.isEmpty()) {
                    finalName = sanitizeFileName(guessed, mimeType);
                }
            }
            String finalMime = mimeType != null ? mimeType : conn.getContentType();
            InputStream in = conn.getInputStream();
            byte[] bytes = readAll(in);
            in.close();
            promptDownloadConfirmation(bytes, null, finalName, finalMime);
        } catch (final Exception e) {
            runOnUiThread(() -> toast("Download failed: " + e.getMessage()));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private byte[] decodeDataUrl(String url) throws Exception {
        int comma = url.indexOf(',');
        if (comma < 0) return new byte[0];
        String meta = url.substring(0, comma).toLowerCase(Locale.US);
        String data = url.substring(comma + 1);
        if (meta.contains(";base64")) {
            return Base64.decode(data, Base64.DEFAULT);
        }
        return URLDecoder.decode(data, "UTF-8").getBytes("UTF-8");
    }

    private String mimeTypeFromDataUrl(String url, String fallback) {
        int colon = url.indexOf(':');
        int semi = url.indexOf(';');
        int comma = url.indexOf(',');
        int end = semi > 0 ? semi : comma;
        if (colon >= 0 && end > colon + 1) {
            return url.substring(colon + 1, end);
        }
        return fallback;
    }

    private interface OnFolderSelectedListener {
        void onFolderSelected(File folder);
    }

    private String getDisplayPath(File folder) {
        if (folder == null) return "0/Download/" + DOWNLOAD_FOLDER;
        String path = folder.getAbsolutePath();
        File externalStorage = Environment.getExternalStorageDirectory();
        String root = externalStorage != null ? externalStorage.getAbsolutePath() : "/storage/emulated/0";
        if (path.startsWith(root)) {
            return "0" + path.substring(root.length());
        }
        return path;
    }

    private android.graphics.drawable.GradientDrawable createDrawable(String bgColor, String strokeColor, int cornerRadiusDp) {
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setColor(Color.parseColor(bgColor));
        gd.setCornerRadius(dp(cornerRadiusDp));
        if (strokeColor != null) {
            gd.setStroke(dp(1), Color.parseColor(strokeColor));
        }
        return gd;
    }

    private void promptDownloadConfirmation(final byte[] data, final File tempSourceFile,
                                            final String defaultFileName, final String mimeType) {
        runOnUiThread(() -> {
            AlertDialog.Builder builder = new AlertDialog.Builder(MainActivity.this);

            LinearLayout layout = new LinearLayout(MainActivity.this);
            layout.setOrientation(LinearLayout.VERTICAL);
            int p = dp(20);
            layout.setPadding(p, p, p, p);

            android.widget.TextView tvTitle = new android.widget.TextView(MainActivity.this);
            tvTitle.setText("Download Confermation");
            tvTitle.setTextSize(18);
            tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            tvTitle.setTextColor(Color.parseColor("#1769aa"));
            layout.addView(tvTitle);

            android.widget.TextView space1 = new android.widget.TextView(MainActivity.this);
            space1.setHeight(dp(12));
            layout.addView(space1);

            android.widget.TextView tvNameLabel = new android.widget.TextView(MainActivity.this);
            tvNameLabel.setText("File Name:");
            tvNameLabel.setTextSize(13);
            tvNameLabel.setTextColor(Color.parseColor("#555555"));
            layout.addView(tvNameLabel);

            final android.widget.EditText etFileName = new android.widget.EditText(MainActivity.this);
            etFileName.setText(defaultFileName);
            etFileName.setTextSize(14);
            etFileName.setPadding(dp(10), dp(10), dp(10), dp(10));
            etFileName.setBackground(createDrawable("#f0f4f8", "#cccccc", dp(6)));
            layout.addView(etFileName);

            android.widget.TextView space2 = new android.widget.TextView(MainActivity.this);
            space2.setHeight(dp(12));
            layout.addView(space2);

            android.widget.TextView tvPathLabel = new android.widget.TextView(MainActivity.this);
            tvPathLabel.setText("Location:");
            tvPathLabel.setTextSize(13);
            tvPathLabel.setTextColor(Color.parseColor("#555555"));
            layout.addView(tvPathLabel);

            final File defaultDir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), DOWNLOAD_FOLDER);
            if (!defaultDir.exists()) defaultDir.mkdirs();
            final File[] currentSelectedDir = new File[]{ defaultDir };

            final android.widget.TextView tvPathValue = new android.widget.TextView(MainActivity.this);
            tvPathValue.setText(getDisplayPath(currentSelectedDir[0]));
            tvPathValue.setTextSize(14);
            tvPathValue.setTypeface(null, android.graphics.Typeface.BOLD);
            tvPathValue.setTextColor(Color.parseColor("#2e7d32"));
            tvPathValue.setPadding(dp(10), dp(10), dp(10), dp(10));
            tvPathValue.setBackground(createDrawable("#e8f5e9", "#a5d6a7", dp(6)));
            layout.addView(tvPathValue);

            android.widget.TextView space3 = new android.widget.TextView(MainActivity.this);
            space3.setHeight(dp(10));
            layout.addView(space3);

            Button btnChangeFolder = new Button(MainActivity.this);
            btnChangeFolder.setText("Change Folder");
            btnChangeFolder.setTextColor(Color.parseColor("#1565c0"));
            btnChangeFolder.setBackground(createDrawable("#e3f2fd", "#90caf9", dp(6)));
            btnChangeFolder.setTextSize(13);
            layout.addView(btnChangeFolder);

            builder.setView(layout);
            builder.setPositiveButton("Download Now", null);
            builder.setNegativeButton("Cancel", null);

            final AlertDialog dialog = builder.create();
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(createDrawable("#ffffff", "#e0e0e0", dp(12)));
            }
            dialog.show();

            Button positiveBtn = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            if (positiveBtn != null) {
                positiveBtn.setTextColor(Color.parseColor("#1769aa"));
                positiveBtn.setTextSize(15);
                positiveBtn.setTypeface(null, android.graphics.Typeface.BOLD);
                positiveBtn.setOnClickListener(v -> {
                    String name = etFileName.getText().toString().trim();
                    if (name.isEmpty()) name = defaultFileName;
                    dialog.dismiss();
                    try {
                        saveDataToFolder(data, tempSourceFile, currentSelectedDir[0], name, mimeType);
                    } catch (Exception e) {
                        toast("Save failed: " + e.getMessage());
                    }
                });
            }

            btnChangeFolder.setOnClickListener(v -> showFolderBrowserDialog(currentSelectedDir[0], folder -> {
                currentSelectedDir[0] = folder;
                tvPathValue.setText(getDisplayPath(folder));
            }));
        });
    }

    private void showFolderBrowserDialog(File startFolder, final OnFolderSelectedListener listener) {
        final File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        final File initial = (startFolder != null && startFolder.exists())
                ? startFolder : new File(downloadsDir, DOWNLOAD_FOLDER);
        if (!initial.exists()) initial.mkdirs();

        final File[] currentDir = new File[]{ initial };

        AlertDialog.Builder builder = new AlertDialog.Builder(MainActivity.this);
        LinearLayout rootLayout = new LinearLayout(MainActivity.this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        rootLayout.setPadding(p, p, p, p);

        android.widget.TextView tvTitle = new android.widget.TextView(MainActivity.this);
        tvTitle.setText("Select Location");
        tvTitle.setTextSize(16);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTitle.setTextColor(Color.parseColor("#333333"));
        rootLayout.addView(tvTitle);

        final android.widget.TextView tvCurrentPath = new android.widget.TextView(MainActivity.this);
        tvCurrentPath.setText(getDisplayPath(currentDir[0]));
        tvCurrentPath.setTextSize(13);
        tvCurrentPath.setTextColor(Color.parseColor("#1565c0"));
        tvCurrentPath.setPadding(dp(8), dp(6), dp(8), dp(6));
        tvCurrentPath.setBackground(createDrawable("#e3f2fd", "#90caf9", dp(4)));
        rootLayout.addView(tvCurrentPath);

        LinearLayout navBar = new LinearLayout(MainActivity.this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setPadding(0, dp(8), 0, dp(8));

        Button btnUp = new Button(MainActivity.this);
        btnUp.setText("🔙 Back");
        btnUp.setTextSize(12);
        btnUp.setBackground(createDrawable("#f5f5f5", "#bdbdbd", dp(4)));

        Button btnNewFolder = new Button(MainActivity.this);
        btnNewFolder.setText("➕ New Folder");
        btnNewFolder.setTextSize(12);
        btnNewFolder.setBackground(createDrawable("#f5f5f5", "#bdbdbd", dp(4)));

        LinearLayout.LayoutParams lpBtn1 = new LinearLayout.LayoutParams(0, dp(38), 1);
        lpBtn1.setMargins(0, 0, dp(4), 0);
        navBar.addView(btnUp, lpBtn1);

        LinearLayout.LayoutParams lpBtn2 = new LinearLayout.LayoutParams(0, dp(38), 1);
        lpBtn2.setMargins(dp(4), 0, 0, 0);
        navBar.addView(btnNewFolder, lpBtn2);
        rootLayout.addView(navBar);

        final android.widget.ListView listView = new android.widget.ListView(MainActivity.this);
        listView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220)));
        rootLayout.addView(listView);

        builder.setView(rootLayout);
        builder.setPositiveButton("Select this folder", null);
        builder.setNegativeButton("Cancel", null);

        final AlertDialog browserDialog = builder.create();
        browserDialog.show();

        final Runnable updateList = new Runnable() {
            @Override
            public void run() {
                tvCurrentPath.setText(getDisplayPath(currentDir[0]));
                File[] files = currentDir[0].listFiles();
                final List<File> folders = new ArrayList<>();
                if (files != null) {
                    for (File f : files) {
                        if (f.isDirectory() && !f.isHidden()) folders.add(f);
                    }
                }
                java.util.Collections.sort(folders, (f1, f2) -> f1.getName().compareToIgnoreCase(f2.getName()));

                List<String> folderNames = new ArrayList<>();
                for (File f : folders) folderNames.add("📁  " + f.getName());
                if (folderNames.isEmpty()) folderNames.add("(Empty Folder)");

                android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                        MainActivity.this, android.R.layout.simple_list_item_1, folderNames);
                listView.setAdapter(adapter);
                listView.setOnItemClickListener((parent, view, position, id) -> {
                    if (!folders.isEmpty() && position < folders.size()) {
                        currentDir[0] = folders.get(position);
                        run();
                    }
                });
            }
        };
        updateList.run();

        btnUp.setOnClickListener(v -> {
            File parent = currentDir[0].getParentFile();
            if (parent != null && parent.canRead()) {
                currentDir[0] = parent;
                updateList.run();
            } else {
                toast("Can't Go Back");
            }
        });

        btnNewFolder.setOnClickListener(v -> {
            AlertDialog.Builder newFolderBuilder = new AlertDialog.Builder(MainActivity.this);
            newFolderBuilder.setTitle("Create New Folder");
            final android.widget.EditText input = new android.widget.EditText(MainActivity.this);
            input.setHint("Folder Name");
            newFolderBuilder.setView(input);
            newFolderBuilder.setPositiveButton("Create Now", (d, which) -> {
                String name = input.getText().toString().trim();
                if (!name.isEmpty()) {
                    File nf = new File(currentDir[0], name);
                    if (nf.mkdirs() || nf.exists()) {
                        currentDir[0] = nf;
                        updateList.run();
                    } else {
                        toast("Can't Create New Folder");
                    }
                }
            });
            newFolderBuilder.setNegativeButton("Cancel", null);
            newFolderBuilder.show();
        });

        Button positiveBtn = browserDialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (positiveBtn != null) {
            positiveBtn.setTextColor(Color.parseColor("#2e7d32"));
            positiveBtn.setTypeface(null, android.graphics.Typeface.BOLD);
            positiveBtn.setOnClickListener(v -> {
                browserDialog.dismiss();
                if (listener != null) listener.onFolderSelected(currentDir[0]);
            });
        }
    }

    private void saveDataToFolder(byte[] data, File tempSource, File targetDir, String fileName, String mimeType) throws Exception {
        if (targetDir == null) {
            targetDir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), DOWNLOAD_FOLDER);
        }
        if (!targetDir.exists()) targetDir.mkdirs();

        String safeName = sanitizeFileName(fileName, mimeType);
        String safeMime = mimeType;
        if (safeMime == null || safeMime.isEmpty() || safeMime.equals("application/octet-stream")) {
            String ext = extensionOf(safeName);
            String guessed = ext != null ? MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) : null;
            if (guessed != null) safeMime = guessed;
        }
        if (safeMime == null || safeMime.isEmpty()) safeMime = "application/octet-stream";
        int semi = safeMime.indexOf(';');
        if (semi > 0) safeMime = safeMime.substring(0, semi).trim();

        File outFile = uniqueFile(targetDir, safeName);
        OutputStream out = new FileOutputStream(outFile);
        if (data != null) {
            out.write(data);
        } else if (tempSource != null) {
            InputStream in = new FileInputStream(tempSource);
            copy(in, out);
            in.close();
        }
        out.flush();
        out.close();

        MediaScannerConnection.scanFile(this,
                new String[]{ outFile.getAbsolutePath() },
                new String[]{ safeMime }, null);

        final String displayLoc = getDisplayPath(targetDir) + "/" + outFile.getName();
        runOnUiThread(() -> toast("Saved: " + displayLoc));
    }

    private File uniqueFile(File dir, String name) {
        File file = new File(dir, name);
        if (!file.exists()) return file;
        String ext = extensionOf(name);
        String base = ext != null ? name.substring(0, name.length() - ext.length() - 1) : name;
        for (int i = 1; i < 1000; i++) {
            File candidate = new File(dir, base + " (" + i + ")" + (ext != null ? "." + ext : ""));
            if (!candidate.exists()) return candidate;
        }
        return file;
    }

    private void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        out.flush();
    }

    private String sanitizeFileName(String name, String mimeType) {
        String clean = name == null ? "" : name.trim();
        clean = clean.replace('\\', '/');
        int slash = clean.lastIndexOf('/');
        if (slash >= 0) clean = clean.substring(slash + 1);
        clean = clean.replaceAll("[<>:\"|?*\\x00-\\x1F]", "_");
        try {
            clean = URLDecoder.decode(clean, "UTF-8");
        } catch (Exception ignored) { }
        if (clean.isEmpty() || clean.equals(".") || clean.equals("..")) clean = "download";
        if (extensionOf(clean) == null && mimeType != null) {
            String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType.split(";")[0].trim());
            if (ext != null) clean = clean + "." + ext;
        }
        return clean;
    }

    private String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return null;
        return name.substring(dot + 1).toLowerCase(Locale.US);
    }

    private void toast(final String message) {
        if (LooperCheck.isMainThread()) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        } else {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show());
        }
    }

    private static class LooperCheck {
        static boolean isMainThread() {
            return android.os.Looper.myLooper() == android.os.Looper.getMainLooper();
        }
    }

    private byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(in, out);
        return out.toByteArray();
    }
}
