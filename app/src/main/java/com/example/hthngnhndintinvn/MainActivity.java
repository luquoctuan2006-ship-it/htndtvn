package com.example.hthngnhndintinvn;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.hthngnhndintinvn.databinding.ActivityMainBinding;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "MainActivity";

    // Ảnh chọn từ thư viện được thu nhỏ khi đọc để khỏi tràn bộ nhớ (cạnh dài tối đa ~1600 px).
    private static final int MAX_GALLERY_SIDE = 1600;

    private ActivityMainBinding binding;
    private boolean isFlashOn = false;

    private Camera camera;
    private ProcessCameraProvider cameraProvider;

    private HistoryManager historyManager;
    private HistoryAdapter historyAdapter;
    private MoneyModelClassifier classifier;

    // Chạy model và đọc ảnh ngoài luồng giao diện để app không bị đứng hình.
    private final ExecutorService workExecutor = Executors.newSingleThreadExecutor();
    private boolean isProcessing = false;

    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) {
                    startCamera();
                } else {
                    Toast.makeText(this, "Cần quyền camera để soi nhận diện tờ tiền.", Toast.LENGTH_SHORT).show();
                    binding.ivCameraPlaceholder.setVisibility(View.VISIBLE);
                }
            });

    private final ActivityResultLauncher<String> galleryLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    processGalleryImage(uri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // TextureView cho phép lấy khung hình hiện tại bằng previewView.getBitmap() ổn định hơn.
        binding.previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);

        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // Initialize Managers
        historyManager = new HistoryManager(this);
        classifier = new MoneyModelClassifier(this);
        if (!classifier.isModelLoaded()) {
            Toast.makeText(this, classifier.getLoadError(), Toast.LENGTH_LONG).show();
        }

        setupHistoryRecyclerView();
        setupClickListeners();

        showScanView();

        // Check camera permission
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void setupHistoryRecyclerView() {
        historyAdapter = new HistoryAdapter();
        binding.rvHistory.setLayoutManager(new LinearLayoutManager(this));
        binding.rvHistory.setAdapter(historyAdapter);
    }

    private void setupClickListeners() {
        // Bottom Navigation Tabs
        binding.tabScan.setOnClickListener(v -> showScanView());
        binding.tabHistory.setOnClickListener(v -> showHistoryView());

        // Header Action Buttons
        binding.btnHelp.setOnClickListener(v -> showHelpDialog());
        binding.btnBack.setOnClickListener(v -> showScanView());
        binding.btnClearHistory.setOnClickListener(v -> {
            historyManager.clearHistory();
            loadHistoryData();
            Toast.makeText(this, "Đã xóa lịch sử nhận diện.", Toast.LENGTH_SHORT).show();
        });

        // Scanner Screen Buttons
        binding.btnCapture.setOnClickListener(v -> captureAndRecognize());
        binding.btnGallery.setOnClickListener(v -> {
            if (!isProcessing) {
                galleryLauncher.launch("image/*");
            }
        });
        binding.btnFlash.setOnClickListener(v -> toggleFlash());

        // Result Screen Buttons
        binding.btnScanAnother.setOnClickListener(v -> showScanView());
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(() -> {
            try {
                cameraProvider = cameraProviderFuture.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(binding.previewView.getSurfaceProvider());

                CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;
                cameraProvider.unbindAll();
                camera = cameraProvider.bindToLifecycle(this, cameraSelector, preview);

                binding.ivCameraPlaceholder.setVisibility(View.GONE);
                binding.tvCameraStatus.setText(R.string.camera_ready);
            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "Lỗi khởi tạo Camera: ", e);
                binding.ivCameraPlaceholder.setVisibility(View.VISIBLE);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void toggleFlash() {
        if (camera != null && camera.getCameraInfo().hasFlashUnit()) {
            isFlashOn = !isFlashOn;
            camera.getCameraControl().enableTorch(isFlashOn);
            binding.btnFlash.setAlpha(isFlashOn ? 1.0f : 0.7f);
            Toast.makeText(this, isFlashOn ? "Đã bật đèn flash" : "Đã tắt đèn flash", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Thiết bị không hỗ trợ đèn flash camera.", Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------------ Nhận diện

    /** Lấy khung hình đang hiển thị trên camera rồi nhận diện. */
    private void captureAndRecognize() {
        if (isProcessing) {
            return;
        }
        // Phải gọi trên luồng giao diện. Trả về null nếu camera chưa chạy.
        final Bitmap frame = binding.previewView.getBitmap();
        if (frame == null) {
            Toast.makeText(this, "Camera chưa sẵn sàng, hãy đợi một chút rồi thử lại.", Toast.LENGTH_SHORT).show();
            return;
        }
        setBusy(true);
        workExecutor.execute(() -> {
            MoneyModelClassifier.Result result = classifier.classify(frame);
            frame.recycle();
            deliverResult(result);
        });
    }

    private void processGalleryImage(Uri uri) {
        if (isProcessing) {
            return;
        }
        setBusy(true);
        workExecutor.execute(() -> {
            MoneyModelClassifier.Result result;
            try {
                Bitmap bitmap = decodeGalleryBitmap(uri);
                if (bitmap == null) {
                    result = MoneyModelClassifier.Result.error("Không thể đọc ảnh chọn từ thư viện.");
                } else {
                    result = classifier.classify(bitmap);
                    bitmap.recycle();
                }
            } catch (Exception e) {
                Log.e(TAG, "Lỗi đọc ảnh thư viện", e);
                result = MoneyModelClassifier.Result.error("Không thể đọc ảnh chọn từ thư viện.");
            }
            deliverResult(result);
        });
    }

    private void deliverResult(MoneyModelClassifier.Result result) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            setBusy(false);
            if (result.status == MoneyModelClassifier.Status.OK) {
                showResultView(result.item, result.confidence);
            } else {
                showMessageView(result);
            }
        });
    }

    private void setBusy(boolean busy) {
        isProcessing = busy;
        binding.btnCapture.setEnabled(!busy);
        binding.btnGallery.setEnabled(!busy);
        binding.btnCapture.setAlpha(busy ? 0.6f : 1.0f);
    }

    /** Đọc ảnh từ thư viện: thu nhỏ khi đọc và xoay đúng chiều theo EXIF. */
    private Bitmap decodeGalleryBitmap(Uri uri) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return null;
            }
            BitmapFactory.decodeStream(in, null, bounds);
        }

        int sample = 1;
        int longestSide = Math.max(bounds.outWidth, bounds.outHeight);
        while (longestSide / sample > MAX_GALLERY_SIDE) {
            sample *= 2;
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        Bitmap bitmap;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return null;
            }
            bitmap = BitmapFactory.decodeStream(in, null, options);
        }
        if (bitmap == null) {
            return null;
        }

        int rotation = 0;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in != null) {
                ExifInterface exif = new ExifInterface(in);
                int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
                if (orientation == ExifInterface.ORIENTATION_ROTATE_90) {
                    rotation = 90;
                } else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) {
                    rotation = 180;
                } else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) {
                    rotation = 270;
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "Không đọc được EXIF, bỏ qua xoay ảnh", e);
        }

        if (rotation != 0) {
            Matrix matrix = new Matrix();
            matrix.postRotate(rotation);
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) {
                bitmap.recycle();
            }
            bitmap = rotated;
        }
        return bitmap;
    }

    // ------------------------------------------------------------------ Màn hình

    private void showScanView() {
        // Header
        binding.headerScan.setVisibility(View.VISIBLE);
        binding.headerResult.setVisibility(View.GONE);
        binding.headerHistory.setVisibility(View.GONE);

        // Body Containers
        binding.layoutScanContainer.setVisibility(View.VISIBLE);
        binding.layoutResultContainer.setVisibility(View.GONE);
        binding.layoutHistoryContainer.setVisibility(View.GONE);

        // Bottom Navigation Active Pill
        binding.tabScan.setBackgroundResource(R.drawable.bg_tab_active);
        binding.tvTabScanText.setTextColor(ContextCompat.getColor(this, R.color.green_tab_active));
        binding.ivTabScanIcon.setColorFilter(ContextCompat.getColor(this, R.color.green_tab_active));

        binding.tabHistory.setBackground(null);
        binding.tvTabHistoryText.setTextColor(ContextCompat.getColor(this, R.color.tab_inactive));
        binding.ivTabHistoryIcon.setColorFilter(ContextCompat.getColor(this, R.color.tab_inactive));
    }

    /** Hiện màn kết quả (phần dùng chung cho cả kết quả OK và thông báo). */
    private void showResultContainer() {
        // Header
        binding.headerScan.setVisibility(View.GONE);
        binding.headerResult.setVisibility(View.VISIBLE);
        binding.headerHistory.setVisibility(View.GONE);

        // Body Containers
        binding.layoutScanContainer.setVisibility(View.GONE);
        binding.layoutResultContainer.setVisibility(View.VISIBLE);
        binding.layoutHistoryContainer.setVisibility(View.GONE);

        // Bottom Navigation Active Pill
        binding.tabScan.setBackgroundResource(R.drawable.bg_tab_active);
        binding.tvTabScanText.setTextColor(ContextCompat.getColor(this, R.color.green_tab_active));
        binding.ivTabScanIcon.setColorFilter(ContextCompat.getColor(this, R.color.green_tab_active));

        binding.tabHistory.setBackground(null);
        binding.tvTabHistoryText.setTextColor(ContextCompat.getColor(this, R.color.tab_inactive));
        binding.ivTabHistoryIcon.setColorFilter(ContextCompat.getColor(this, R.color.tab_inactive));
    }

    /** Nhận diện thành công, độ tin cậy >= 80%. */
    private void showResultView(MoneyItem item, float confidence) {
        binding.ivResultCheck.setVisibility(View.VISIBLE);
        binding.tvResultLabelHeader.setVisibility(View.VISIBLE);
        binding.tvResultLabelCurrency.setVisibility(View.VISIBLE);

        binding.tvResultValue.setText(item.getValueFormatted());
        binding.tvResultWords.setText(item.getWords());
        binding.tvResultFooter.setText(getString(R.string.result_footer, Math.round(confidence * 100f)));

        showResultContainer();

        // Save to History (chỉ lưu kết quả đã chắc chắn)
        historyManager.addHistory(item.getValueWithUnit(), item.getWords());
    }

    /** Không chắc / không phải tiền / lỗi: KHÔNG đưa ra mệnh giá, KHÔNG lưu lịch sử. */
    private void showMessageView(MoneyModelClassifier.Result result) {
        binding.ivResultCheck.setVisibility(View.GONE);
        binding.tvResultLabelHeader.setVisibility(View.GONE);
        binding.tvResultLabelCurrency.setVisibility(View.GONE);

        binding.tvResultValue.setText("?");
        binding.tvResultWords.setText(result.message);
        binding.tvResultFooter.setText("");

        showResultContainer();
    }

    private void showHistoryView() {
        // Header
        binding.headerScan.setVisibility(View.GONE);
        binding.headerResult.setVisibility(View.GONE);
        binding.headerHistory.setVisibility(View.VISIBLE);

        // Body Containers
        binding.layoutScanContainer.setVisibility(View.GONE);
        binding.layoutResultContainer.setVisibility(View.GONE);
        binding.layoutHistoryContainer.setVisibility(View.VISIBLE);

        // Bottom Navigation Active Pill
        binding.tabHistory.setBackgroundResource(R.drawable.bg_tab_active);
        binding.tvTabHistoryText.setTextColor(ContextCompat.getColor(this, R.color.green_tab_active));
        binding.ivTabHistoryIcon.setColorFilter(ContextCompat.getColor(this, R.color.green_tab_active));

        binding.tabScan.setBackground(null);
        binding.tvTabScanText.setTextColor(ContextCompat.getColor(this, R.color.tab_inactive));
        binding.ivTabScanIcon.setColorFilter(ContextCompat.getColor(this, R.color.tab_inactive));

        loadHistoryData();
    }

    private void loadHistoryData() {
        List<HistoryItem> items = historyManager.getHistory();
        historyAdapter.setItems(items);
        if (items.isEmpty()) {
            binding.tvEmptyHistory.setVisibility(View.VISIBLE);
            binding.rvHistory.setVisibility(View.GONE);
        } else {
            binding.tvEmptyHistory.setVisibility(View.GONE);
            binding.rvHistory.setVisibility(View.VISIBLE);
        }
    }

    private void showHelpDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_help, null);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .create();

        dialogView.findViewById(R.id.btn_close_help).setOnClickListener(v -> dialog.dismiss());

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        dialog.show();
    }

    @Override
    protected void onDestroy() {
        workExecutor.shutdownNow();
        if (classifier != null) {
            classifier.close();
        }
        super.onDestroy();
    }
}
