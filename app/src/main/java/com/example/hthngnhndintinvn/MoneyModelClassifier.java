package com.example.hthngnhndintinvn;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Log;

// LiteRT 1.x giữ nguyên tên package cũ org.tensorflow.lite cho các lớp Java.
import org.tensorflow.lite.Interpreter;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Nhận diện mệnh giá tiền bằng model TFLite (MobileNetV2) đặt trong assets/.
 *
 * Đầu vào model (giống hệt lúc train): ảnh RGB 224x224, float32, chia 255 (0..1).
 * Đầu ra: 10 xác suất theo đúng thứ tự trong labels.txt
 * (9 mệnh giá + "không phải tiền").
 *
 * Kết quả chỉ được coi là chắc chắn khi độ tin cậy >= CONFIDENCE_THRESHOLD (80%).
 */
public class MoneyModelClassifier implements AutoCloseable {

    public enum Status {
        OK,         // nhận diện được một mệnh giá với độ tin cậy đủ cao
        UNSURE,     // chưa chắc chắn -> yêu cầu chụp lại
        NOT_MONEY,  // model cho rằng trong ảnh không có tờ tiền
        ERROR       // lỗi (chưa nạp được model, không có ảnh...)
    }

    public static class Result {
        public final Status status;
        public final MoneyItem item;     // chỉ có khi status == OK
        public final float confidence;   // xác suất của nhãn cao nhất, 0..1
        public final String message;     // câu hiển thị / đọc to khi status != OK

        Result(Status status, MoneyItem item, float confidence, String message) {
            this.status = status;
            this.item = item;
            this.confidence = confidence;
            this.message = message;
        }

        public static Result error(String message) {
            return new Result(Status.ERROR, null, 0f, message);
        }
    }

    private static final String TAG = "MoneyModelClassifier";

    private static final String MODEL_FILE = "money_float32.tflite";
    private static final String LABELS_FILE = "labels.txt";

    public static final int INPUT_SIZE = 224;
    public static final float CONFIDENCE_THRESHOLD = 0.80f;

    // Ảnh lúc train là frame webcam 192x144 rồi mới resize lên 224x224.
    // Ảnh từ camera điện thoại rất lớn và nét hơn, nên thu về 192x144 trước để giống lúc train.
    // Đặt USE_TRAINING_RESOLUTION = false nếu muốn resize thẳng về 224x224.
    private static final boolean USE_TRAINING_RESOLUTION = true;
    private static final int SOURCE_WIDTH = 192;
    private static final int SOURCE_HEIGHT = 144;

    static final String MSG_UNSURE =
            "Chưa chắc chắn về mệnh giá. Hãy giữ tờ tiền thẳng, đủ sáng, nằm gọn trong khung rồi thử lại.";
    static final String MSG_NOT_MONEY =
            "Không thấy tờ tiền trong ảnh. Hãy đặt tờ tiền vào khung rồi thử lại.";
    static final String MSG_NO_IMAGE = "Không lấy được ảnh. Hãy thử lại.";
    static final String MSG_ERROR = "Không nhận diện được. Hãy thử lại.";

    private Interpreter interpreter;
    private List<String> labels = new ArrayList<>();
    private long[] labelAmounts = new long[0]; // số tiền của từng nhãn, -1 nếu không phải mệnh giá
    private ByteBuffer inputBuffer;
    private int[] pixels;
    private String loadError = null;

    public MoneyModelClassifier(Context context) {
        try {
            try (InputStream in = context.getAssets().open(LABELS_FILE)) {
                labels = parseLabels(in);
            }
            labelAmounts = new long[labels.size()];
            for (int i = 0; i < labels.size(); i++) {
                labelAmounts[i] = amountOf(labels.get(i));
            }

            interpreter = new Interpreter(readModel(context));

            int[] outputShape = interpreter.getOutputTensor(0).shape();
            int outputCount = outputShape[outputShape.length - 1];
            if (outputCount != labels.size()) {
                throw new IllegalStateException("Model có " + outputCount + " đầu ra nhưng labels.txt có "
                        + labels.size() + " nhãn.");
            }

            inputBuffer = ByteBuffer.allocateDirect(4 * INPUT_SIZE * INPUT_SIZE * 3)
                    .order(ByteOrder.nativeOrder());
            pixels = new int[INPUT_SIZE * INPUT_SIZE];
        } catch (Exception e) {
            Log.e(TAG, "Không nạp được model", e);
            loadError = "Không nạp được model (" + MODEL_FILE + " / " + LABELS_FILE
                    + " trong assets): " + e.getMessage();
            if (interpreter != null) {
                interpreter.close();
                interpreter = null;
            }
        }
    }

    public boolean isModelLoaded() {
        return interpreter != null;
    }

    public String getLoadError() {
        return loadError;
    }

    /** Phân loại ảnh tờ tiền (từ camera hoặc thư viện ảnh). Không recycle bitmap truyền vào. */
    public synchronized Result classify(Bitmap source) {
        if (interpreter == null) {
            return Result.error(MSG_ERROR);
        }
        if (source == null || source.getWidth() < 2 || source.getHeight() < 2) {
            return Result.error(MSG_NO_IMAGE);
        }

        Bitmap prepared = null;
        try {
            prepared = preprocess(source);
            fillInput(prepared);

            float[][] output = new float[1][labels.size()];
            interpreter.run(inputBuffer, output);
            Log.d(TAG, "Xác suất " + labels + ": " + Arrays.toString(output[0]));

            return decide(output[0], labelAmounts, CONFIDENCE_THRESHOLD);
        } catch (Exception e) {
            Log.e(TAG, "Lỗi khi chạy model", e);
            return Result.error(MSG_ERROR);
        } finally {
            if (prepared != null && prepared != source) {
                prepared.recycle();
            }
        }
    }

    @Override
    public synchronized void close() {
        if (interpreter != null) {
            interpreter.close();
            interpreter = null;
        }
    }

    // ------------------------------------------------------------------ Logic quyết định

    /**
     * Từ các xác suất, quyết định hiển thị gì:
     *  - tin cậy thấp            -> UNSURE (không đoán bừa)
     *  - nhãn "không phải tiền"  -> NOT_MONEY
     *  - còn lại                 -> OK với đúng mệnh giá
     */
    static Result decide(float[] probabilities, long[] amounts, float threshold) {
        if (probabilities == null || probabilities.length == 0 || probabilities.length != amounts.length) {
            return Result.error(MSG_ERROR);
        }
        int best = 0;
        for (int i = 1; i < probabilities.length; i++) {
            if (probabilities[i] > probabilities[best]) {
                best = i;
            }
        }
        float confidence = probabilities[best];

        if (confidence < threshold) {
            return new Result(Status.UNSURE, null, confidence, MSG_UNSURE);
        }
        if (amounts[best] < 0) {
            return new Result(Status.NOT_MONEY, null, confidence, MSG_NOT_MONEY);
        }
        MoneyItem item = MoneyItem.findByAmount(amounts[best]);
        if (item == null) {
            return new Result(Status.UNSURE, null, confidence, MSG_UNSURE);
        }
        return new Result(Status.OK, item, confidence, "");
    }

    // ------------------------------------------------------------------ Nhãn

    /** Đọc labels.txt: bỏ BOM, bỏ \r (file tạo trên Windows), chuẩn hóa Unicode về NFC. */
    static List<String> parseLabels(InputStream in) throws IOException {
        List<String> result = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.replace("\uFEFF", "").trim();
                if (!line.isEmpty()) {
                    result.add(Normalizer.normalize(line, Normalizer.Form.NFC));
                }
            }
        }
        return result;
    }

    /** "50000" -> 50000; nhãn không phải toàn chữ số (ví dụ "không phải tiền") -> -1. */
    static long amountOf(String label) {
        if (label == null || label.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
        }
        try {
            return Long.parseLong(label);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ Tiền xử lý ảnh

    /** Vùng cắt chính giữa tỷ lệ 4:3 (ngang) lớn nhất: {x, y, rộng, cao}. */
    static int[] centerCrop43(int width, int height) {
        int cropW;
        int cropH;
        if (width * 3L >= height * 4L) {
            cropH = height;
            cropW = (int) (height * 4L / 3L);
        } else {
            cropW = width;
            cropH = (int) (width * 3L / 4L);
        }
        return new int[]{(width - cropW) / 2, (height - cropH) / 2, cropW, cropH};
    }

    /** Trả về bitmap MỚI 224x224 (luôn khác với src). */
    private static Bitmap preprocess(Bitmap src) {
        // Ảnh train có tỷ lệ 4:3 -> cắt chính giữa về 4:3 để tờ tiền không bị méo khác lúc train.
        int[] r = centerCrop43(src.getWidth(), src.getHeight());
        Bitmap cropped = Bitmap.createBitmap(src, r[0], r[1], r[2], r[3]);

        Bitmap small = cropped;
        if (USE_TRAINING_RESOLUTION) {
            small = downscale(cropped, SOURCE_WIDTH, SOURCE_HEIGHT);
            if (cropped != src && cropped != small) {
                cropped.recycle();
            }
        }

        Bitmap input = Bitmap.createScaledBitmap(small, INPUT_SIZE, INPUT_SIZE, true);
        if (small != src && small != input) {
            small.recycle();
        }
        return input;
    }

    /** Thu nhỏ từng bước (chia đôi) để chất lượng gần với INTER_AREA của OpenCV lúc train. */
    private static Bitmap downscale(Bitmap bmp, int targetW, int targetH) {
        Bitmap current = bmp;
        while (current.getWidth() / 2 >= targetW && current.getHeight() / 2 >= targetH) {
            Bitmap half = Bitmap.createScaledBitmap(current, current.getWidth() / 2,
                    current.getHeight() / 2, true);
            if (current != bmp) {
                current.recycle();
            }
            current = half;
        }
        Bitmap result = Bitmap.createScaledBitmap(current, targetW, targetH, true);
        if (current != bmp && current != result) {
            current.recycle();
        }
        return result;
    }

    /** Ghi bitmap vào buffer: RGB, float32, chia 255. KHÔNG chuẩn hóa thêm (model đã có sẵn). */
    private void fillInput(Bitmap bitmap) {
        bitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE);
        inputBuffer.rewind();
        for (int p : pixels) {
            inputBuffer.putFloat(((p >> 16) & 0xFF) / 255f); // R
            inputBuffer.putFloat(((p >> 8) & 0xFF) / 255f);  // G
            inputBuffer.putFloat((p & 0xFF) / 255f);         // B
        }
        inputBuffer.rewind();
    }

    private static ByteBuffer readModel(Context context) throws IOException {
        try (InputStream in = context.getAssets().open(MODEL_FILE)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(10 * 1024 * 1024);
            byte[] chunk = new byte[64 * 1024];
            int n;
            while ((n = in.read(chunk)) != -1) {
                out.write(chunk, 0, n);
            }
            byte[] data = out.toByteArray();
            ByteBuffer buffer = ByteBuffer.allocateDirect(data.length).order(ByteOrder.nativeOrder());
            buffer.put(data);
            buffer.rewind();
            return buffer;
        }
    }
}
