package com.sadienur.retrokamera;

import android.Manifest;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExposureState;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends ComponentActivity {

    private static final String[] FILTER_NAMES = {"NORMAL", "SICAK", "SOLUK", "S/B"};
    private static final int ORANGE = Color.rgb(232, 145, 58);

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final TextView[] filterButtons = new TextView[FILTER_NAMES.length];

    private PreviewView preview;
    private ProcessCameraProvider provider;
    private Camera camera;
    private ImageCapture capture;
    private SeekBar exposure;
    private TextView flashButton, dateButton, shutter;

    private int filter = 1;
    private boolean front = false;
    private boolean flash = false;
    private boolean dateStamp = true;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildScreen();
        selectFilter(filter);
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            toast("Kamera izni gerekli. Ayarlar > Uygulamalar > Retro Kamera > İzinler");
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.shutdown();
    }

    private void buildScreen() {
        LinearLayout root = column();
        root.setBackgroundColor(Color.rgb(28, 26, 25));
        root.setFitsSystemWindows(true);
        root.setPadding(dp(12), dp(8), dp(12), dp(12));

        LinearLayout top = row();
        flashButton = button("FLAŞ KAPALI");
        flashButton.setOnClickListener(v -> {
            flash = !flash;
            flashButton.setText(flash ? "FLAŞ AÇIK" : "FLAŞ KAPALI");
            if (capture != null) {
                capture.setFlashMode(flash ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF);
            }
        });
        dateButton = button("TARİH AÇIK");
        dateButton.setOnClickListener(v -> {
            dateStamp = !dateStamp;
            dateButton.setText(dateStamp ? "TARİH AÇIK" : "TARİH KAPALI");
        });
        top.addView(flashButton, weighted());
        top.addView(dateButton, weighted());
        root.addView(top);

        // Viewfinder: a 3:4 window inside a metal-coloured frame.
        FrameLayout holder = new FrameLayout(this);
        FrameLayout frame = new FrameLayout(this) {
            @Override
            protected void onMeasure(int w, int h) {
                int width = MeasureSpec.getSize(w);
                int height = MeasureSpec.getSize(h);
                int pad = getPaddingLeft() * 2;
                int innerW = Math.min(width - pad, (height - pad) * 3 / 4);
                super.onMeasure(
                        MeasureSpec.makeMeasureSpec(innerW + pad, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(innerW * 4 / 3 + pad, MeasureSpec.EXACTLY));
            }
        };
        frame.setBackground(rounded(Color.rgb(150, 145, 138), dp(14)));
        frame.setPadding(dp(8), dp(8), dp(8), dp(8));
        preview = new PreviewView(this);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        frame.addView(preview);
        holder.addView(frame, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(holder, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView label = button("POZLAMA");
        label.setBackground(null);
        root.addView(label);
        exposure = new SeekBar(this);
        exposure.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser && camera != null) {
                    int min = camera.getCameraInfo().getExposureState()
                            .getExposureCompensationRange().getLower();
                    camera.getCameraControl().setExposureCompensationIndex(min + value);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        root.addView(exposure);

        LinearLayout filters = row();
        for (int i = 0; i < FILTER_NAMES.length; i++) {
            final int index = i;
            filterButtons[i] = button(FILTER_NAMES[i]);
            filterButtons[i].setOnClickListener(v -> selectFilter(index));
            filters.addView(filterButtons[i], weighted());
        }
        root.addView(filters);

        LinearLayout bottom = row();
        bottom.setPadding(0, dp(10), 0, 0);
        TextView gallery = button("GALERİ");
        gallery.setOnClickListener(v -> openGallery());

        shutter = new TextView(this);
        GradientDrawable ring = rounded(Color.rgb(205, 200, 192), dp(40));
        ring.setStroke(dp(6), Color.rgb(90, 85, 80));
        shutter.setBackground(ring);
        shutter.setContentDescription("Fotoğraf çek");
        shutter.setOnClickListener(v -> takePhoto());

        TextView flip = button("ÇEVİR");
        flip.setOnClickListener(v -> {
            front = !front;
            bindCamera();
        });

        bottom.addView(gallery, weighted());
        bottom.addView(shutter, new LinearLayout.LayoutParams(dp(80), dp(80)));
        bottom.addView(flip, weighted());
        root.addView(bottom);

        setContentView(root);
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                provider = future.get();
                bindCamera();
            } catch (Exception e) {
                toast("Kamera açılamadı");
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindCamera() {
        if (provider == null) return;
        try {
            Preview use = new Preview.Builder().build();
            use.setSurfaceProvider(preview.getSurfaceProvider());
            capture = new ImageCapture.Builder()
                    .setFlashMode(flash ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF)
                    .build();
            provider.unbindAll();
            camera = provider.bindToLifecycle(this,
                    front ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA,
                    use, capture);
            ExposureState state = camera.getCameraInfo().getExposureState();
            exposure.setEnabled(state.isExposureCompensationSupported());
            int min = state.getExposureCompensationRange().getLower();
            int max = state.getExposureCompensationRange().getUpper();
            exposure.setMax(max - min);
            exposure.setProgress(state.getExposureCompensationIndex() - min);
        } catch (Exception e) {
            toast("Kamera açılamadı");
        }
    }

    private static ColorMatrix matrixFor(int filter) {
        ColorMatrix m = new ColorMatrix();
        if (filter == 1) {           // warm
            m.set(new float[]{
                    1.12f, 0.04f, 0, 0, 6,
                    0, 1.02f, 0, 0, 2,
                    0, 0, 0.86f, 0, 0,
                    0, 0, 0, 1, 0});
        } else if (filter == 2) {    // faded film
            m.setSaturation(0.65f);
            m.postConcat(new ColorMatrix(new float[]{
                    0.86f, 0, 0, 0, 30,
                    0, 0.86f, 0, 0, 27,
                    0, 0, 0.82f, 0, 30,
                    0, 0, 0, 1, 0}));
        } else if (filter == 3) {    // black and white
            m.setSaturation(0);
        }
        return m;
    }

    private void selectFilter(int index) {
        filter = index;
        for (int i = 0; i < filterButtons.length; i++) {
            filterButtons[i].setTextColor(i == index ? ORANGE : Color.WHITE);
        }
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(matrixFor(index)));
        preview.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
    }

    private void takePhoto() {
        if (capture == null) return;
        shutter.setEnabled(false);
        shutter.setAlpha(0.4f);
        final int chosen = filter;
        final boolean mirror = front;
        final boolean stamp = dateStamp;
        capture.takePicture(worker, new ImageCapture.OnImageCapturedCallback() {
            @Override
            public void onCaptureSuccess(ImageProxy image) {
                String message = "Kaydedildi";
                try {
                    Bitmap source = image.toBitmap();
                    Matrix turn = new Matrix();
                    turn.postRotate(image.getImageInfo().getRotationDegrees());
                    if (mirror) turn.postScale(-1, 1);
                    Bitmap upright = Bitmap.createBitmap(source, 0, 0,
                            source.getWidth(), source.getHeight(), turn, true);
                    save(develop(upright, chosen, stamp));
                } catch (Exception | OutOfMemoryError e) {
                    message = "Kaydedilemedi";
                } finally {
                    image.close();
                }
                finishShot(message);
            }

            @Override
            public void onError(ImageCaptureException e) {
                finishShot("Fotoğraf çekilemedi");
            }
        });
    }

    private void finishShot(String message) {
        runOnUiThread(() -> {
            shutter.setEnabled(true);
            shutter.setAlpha(1f);
            toast(message);
        });
    }

    private Bitmap develop(Bitmap photo, int chosen, boolean stamp) {
        Bitmap out = Bitmap.createBitmap(photo.getWidth(), photo.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setColorFilter(new ColorMatrixColorFilter(matrixFor(chosen)));
        canvas.drawBitmap(photo, 0, 0, paint);
        if (stamp) {
            float size = Math.min(out.getWidth(), out.getHeight()) * 0.04f;
            Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
            text.setColor(Color.rgb(255, 150, 40));
            text.setTextSize(size);
            text.setTypeface(Typeface.MONOSPACE);
            text.setTextAlign(Paint.Align.RIGHT);
            text.setShadowLayer(size / 5, 0, 0, Color.argb(160, 120, 40, 0));
            String date = new SimpleDateFormat("''yy MM dd", Locale.US).format(new Date());
            canvas.drawText(date, out.getWidth() - size, out.getHeight() - size, text);
        }
        return out;
    }

    private void save(Bitmap bitmap) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "retro_" + System.currentTimeMillis() + ".jpg");
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/RetroKamera");
        Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("insert failed");
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null || !bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                throw new IOException("write failed");
            }
        }
    }

    private void openGallery() {
        try {
            startActivity(android.content.Intent.makeMainSelectorActivity(
                    android.content.Intent.ACTION_MAIN, android.content.Intent.CATEGORY_APP_GALLERY));
        } catch (Exception e) {
            toast("Galeri uygulamasını aç: RetroKamera albümü");
        }
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER);
        return layout;
    }

    private TextView button(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.WHITE);
        view.setTextSize(13);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(6), dp(10), dp(6), dp(10));
        view.setBackground(rounded(Color.rgb(52, 48, 46), dp(8)));
        return view;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(4), dp(4), dp(4), dp(4));
        return params;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
