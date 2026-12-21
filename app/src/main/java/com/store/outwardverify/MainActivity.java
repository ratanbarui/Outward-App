package com.store.outwardverify;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.Image;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String APP_URL = "https://appassets.androidplatform.net/assets/www/index.html";

    private WebView webView;
    private FrameLayout nativeScannerContainer;
    private PreviewView previewView;
    private Button btnNativeTorch;
    private TextView tvScannerHint;

    private ValueCallback<Uri[]> filePathCallback;
    private ProcessCameraProvider cameraProvider;
    private Camera activeCamera;
    private BarcodeScanner barcodeScanner;
    private ExecutorService cameraExecutor;

    private boolean scannerVisible = false;
    private boolean useFrontCamera = false;
    private boolean torchOn = false;

    private final ActivityResultLauncher<Intent> filePickerLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (filePathCallback == null) return;
                Uri[] uris = null;
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri singleUri = result.getData().getData();
                    if (singleUri != null) {
                        uris = new Uri[]{singleUri};
                    }
                }
                filePathCallback.onReceiveValue(uris);
                filePathCallback = null;
            });

    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    openNativeScannerInternal();
                } else {
                    Toast.makeText(this, "Camera permission is required for barcode scanning", Toast.LENGTH_LONG).show();
                    notifyWebCameraClosed();
                }
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webView);
        nativeScannerContainer = findViewById(R.id.nativeScannerContainer);
        previewView = findViewById(R.id.previewView);
        btnNativeTorch = findViewById(R.id.btnNativeTorch);
        Button btnNativeFlip = findViewById(R.id.btnNativeFlip);
        Button btnNativeClose = findViewById(R.id.btnNativeClose);
        tvScannerHint = findViewById(R.id.tvScannerHint);

        cameraExecutor = Executors.newSingleThreadExecutor();

        BarcodeScannerOptions options = new BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                        Barcode.FORMAT_EAN_13,
                        Barcode.FORMAT_EAN_8,
                        Barcode.FORMAT_CODE_128,
                        Barcode.FORMAT_CODE_39,
                        Barcode.FORMAT_CODE_93,
                        Barcode.FORMAT_UPC_A,
                        Barcode.FORMAT_UPC_E,
                        Barcode.FORMAT_ITF,
                        Barcode.FORMAT_CODABAR,
                        Barcode.FORMAT_QR_CODE,
                        Barcode.FORMAT_DATA_MATRIX
                )
                .build();
        barcodeScanner = BarcodeScanning.getClient(options);

        btnNativeTorch.setOnClickListener(v -> toggleNativeTorch());
        btnNativeFlip.setOnClickListener(v -> {
            useFrontCamera = !useFrontCamera;
            if (scannerVisible) {
                startCameraX();
            }
        });
        btnNativeClose.setOnClickListener(v -> closeNativeScannerInternal(true));

        setupWebView();
        setupBackNavigation();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        final WebViewAssetLoader assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccess(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null && "appassets.androidplatform.net".equals(uri.getHost())) {
                    return assetLoader.shouldInterceptRequest(uri);
                }
                // Strict offline mode: block all external network requests
                return new WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        new ByteArrayInputStream(new byte[0])
                );
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(
                    WebView webView,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams
            ) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;

                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                try {
                    filePickerLauncher.launch(intent);
                } catch (Exception e) {
                    MainActivity.this.filePathCallback = null;
                    Toast.makeText(MainActivity.this, "Cannot open file picker: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    return false;
                }
                return true;
            }
        });

        webView.loadUrl(APP_URL);
    }

    private void setupBackNavigation() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (scannerVisible) {
                    closeNativeScannerInternal(true);
                    return;
                }
                webView.evaluateJavascript("window.handleAndroidBack ? window.handleAndroidBack() : false", value -> {
                    if (!"true".equals(value)) {
                        setEnabled(false);
                        getOnBackPressedDispatcher().onBackPressed();
                    }
                });
            }
        });
    }

    private void openNativeScanner() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            openNativeScannerInternal();
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void openNativeScannerInternal() {
        scannerVisible = true;
        torchOn = false;
        btnNativeTorch.setText("Torch: OFF");
        tvScannerHint.setText("Aim barcode inside frame");
        nativeScannerContainer.setVisibility(View.VISIBLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        startCameraX();
    }

    private void closeNativeScannerInternal(boolean notifyWeb) {
        scannerVisible = false;
        torchOn = false;
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
        activeCamera = null;
        nativeScannerContainer.setVisibility(View.GONE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (notifyWeb) {
            notifyWebCameraClosed();
        }
    }

    private void notifyWebCameraClosed() {
        runOnUiThread(() -> webView.evaluateJavascript("window.onNativeCameraClosed && window.onNativeCameraClosed()", null));
    }

    private void startCameraX() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                if (!scannerVisible) return;

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                ImageAnalysis imageAnalysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();

                imageAnalysis.setAnalyzer(cameraExecutor, this::analyzeImageProxy);

                CameraSelector selector = useFrontCamera
                        ? CameraSelector.DEFAULT_FRONT_CAMERA
                        : CameraSelector.DEFAULT_BACK_CAMERA;

                cameraProvider.unbindAll();
                activeCamera = cameraProvider.bindToLifecycle(this, selector, preview, imageAnalysis);

                boolean hasFlash = activeCamera.getCameraInfo().hasFlashUnit();
                btnNativeTorch.setVisibility(hasFlash ? View.VISIBLE : View.GONE);
                torchOn = false;
                btnNativeTorch.setText("Torch: OFF");
            } catch (Exception e) {
                Toast.makeText(this, "Camera failed to start: " + e.getMessage(), Toast.LENGTH_LONG).show();
                closeNativeScannerInternal(true);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    @ExperimentalGetImage
    private void analyzeImageProxy(@NonNull ImageProxy imageProxy) {
        Image mediaImage = imageProxy.getImage();
        if (mediaImage == null || !scannerVisible) {
            imageProxy.close();
            return;
        }
        InputImage inputImage = InputImage.fromMediaImage(
                mediaImage,
                imageProxy.getImageInfo().getRotationDegrees()
        );
        barcodeScanner.process(inputImage)
                .addOnSuccessListener(barcodes -> {
                    if (!scannerVisible || barcodes == null || barcodes.isEmpty()) return;
                    for (Barcode bc : barcodes) {
                        String raw = bc.getRawValue();
                        if (raw != null && !raw.trim().isEmpty()) {
                            final String code = raw.trim();
                            runOnUiThread(() -> {
                                tvScannerHint.setText("Scanned: " + code);
                                String js = "window.onNativeBarcodeScanned && window.onNativeBarcodeScanned("
                                        + JSONObject.quote(code) + ");";
                                webView.evaluateJavascript(js, null);
                            });
                            break;
                        }
                    }
                })
                .addOnCompleteListener(task -> imageProxy.close());
    }

    private void toggleNativeTorch() {
        if (activeCamera == null || !activeCamera.getCameraInfo().hasFlashUnit()) {
            Toast.makeText(this, "Flashlight unavailable", Toast.LENGTH_SHORT).show();
            return;
        }
        torchOn = !torchOn;
        activeCamera.getCameraControl().enableTorch(torchOn);
        btnNativeTorch.setText(torchOn ? "Torch: ON" : "Torch: OFF");
    }

    private String sanitizeFilename(String name) {
        if (name == null || name.trim().isEmpty()) return "Outward_Report.csv";
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private void saveCsvToDownloads(String filename, String content) {
        String safeName = sanitizeFilename(filename);
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, safeName);
                values.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
                values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OutwardVerification");

                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new Exception("Unable to create Downloads entry");
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new Exception("Unable to open output stream");
                    os.write(bytes);
                }
                Toast.makeText(this, "Saved: Downloads/OutwardVerification/" + safeName, Toast.LENGTH_LONG).show();
            } else {
                File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (dir == null) dir = getFilesDir();
                if (!dir.exists()) dir.mkdirs();
                File outFile = new File(dir, safeName);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    fos.write(bytes);
                }
                Toast.makeText(this, "Saved: " + outFile.getAbsolutePath(), Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void shareCsvReport(String filename, String content) {
        String safeName = sanitizeFilename(filename);
        try {
            File exportDir = new File(getCacheDir(), "exports");
            if (!exportDir.exists()) exportDir.mkdirs();
            File outFile = new File(exportDir, safeName);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
            Uri contentUri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    outFile
            );
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("text/csv");
            shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            shareIntent.putExtra(Intent.EXTRA_SUBJECT, safeName);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, "Share Outward Report"));
        } catch (Exception e) {
            Toast.makeText(this, "Share failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void triggerVibration(String status) {
        try {
            Vibrator vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator == null || !vibrator.hasVibrator()) return;

            long[] pattern;
            if ("MATCH".equals(status)) {
                pattern = new long[]{0, 55};
            } else if ("EXCESS".equals(status)) {
                pattern = new long[]{0, 90, 50, 90};
            } else if ("STYLE_MATCH".equals(status)) {
                pattern = new long[]{0, 70, 50, 150};
            } else {
                pattern = new long[]{0, 260};
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
            } else {
                vibrator.vibrate(pattern, -1);
            }
        } catch (Exception ignored) {
        }
    }

    public class AndroidBridge {
        @JavascriptInterface
        public void startNativeScanner() {
            runOnUiThread(MainActivity.this::openNativeScanner);
        }

        @JavascriptInterface
        public void stopNativeScanner() {
            runOnUiThread(() -> closeNativeScannerInternal(false));
        }

        @JavascriptInterface
        public void saveCsvFile(String filename, String content) {
            runOnUiThread(() -> saveCsvToDownloads(filename, content));
        }

        @JavascriptInterface
        public void shareCsvFile(String filename, String content) {
            runOnUiThread(() -> shareCsvReport(filename, content));
        }

        @JavascriptInterface
        public void vibratePattern(String status) {
            runOnUiThread(() -> triggerVibration(status));
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (scannerVisible) {
            closeNativeScannerInternal(true);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (barcodeScanner != null) {
            barcodeScanner.close();
        }
        if (cameraExecutor != null) {
            cameraExecutor.shutdown();
        }
    }
}
