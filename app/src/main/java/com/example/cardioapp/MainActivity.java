package com.example.cardioapp;

import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.Image;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.pose.PoseDetection;
import com.google.mlkit.vision.pose.PoseDetector;
import com.google.mlkit.vision.pose.accurate.AccuratePoseDetectorOptions;

public class MainActivity extends AppCompatActivity {

    TextView tvStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);

        // Vista previa de cámara
        PreviewView preview = findViewById(R.id.cameraPreview);

        // Overlay donde dibujamos las líneas del esqueleto
        PoseOverlay overlay = findViewById(R.id.poseOverlay);

        // Iniciar detección de poses
        startPoseDetection(preview, overlay);
    }


    private void startPoseDetection(PreviewView previewView, PoseOverlay overlay) {

        AccuratePoseDetectorOptions options =
                new AccuratePoseDetectorOptions.Builder()
                        .setDetectorMode(AccuratePoseDetectorOptions.STREAM_MODE)
                        .build();

        PoseDetector detector = PoseDetection.getClient(options);

        ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                ProcessCameraProvider.getInstance(this);

        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();

                // PREVIEW
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                // CÁMARA FRONTAL
                CameraSelector cameraSelector = new CameraSelector.Builder()
                        .requireLensFacing(CameraSelector.LENS_FACING_BACK)
                        .build();

                // Avisar al overlay que invierta coordenadas
                overlay.setFrontCamera(false);

                // ANALYSIS
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();

                analysis.setAnalyzer(
                        ContextCompat.getMainExecutor(this),
                        imageProxy -> {

                            @SuppressWarnings("UnsafeOptInUsageError")
                            Image mediaImage = imageProxy.getImage();

                            if (mediaImage != null) {

                                InputImage image = InputImage.fromMediaImage(
                                        mediaImage,
                                        imageProxy.getImageInfo().getRotationDegrees()
                                );

                                detector.process(image)
                                        .addOnSuccessListener(pose -> {

                                            overlay.setPose(pose);

                                            // Determinar postura
                                            String posture = overlay.detectPosture();

                                            if (posture != null) {
                                                runOnUiThread(() -> {
                                                    if (posture.equals("parado")) {
                                                        tvStatus.setText("POSTURA CORRECTA: PARADO");
                                                        tvStatus.setTextColor(Color.GREEN);
                                                    } else {
                                                        tvStatus.setText("MALA POSTURA: " + posture.toUpperCase());
                                                        tvStatus.setTextColor(Color.RED);
                                                    }
                                                });
                                            }

                                        })
                                        .addOnCompleteListener(task -> imageProxy.close());

                            } else {
                                imageProxy.close();
                            }
                        }
                );

                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, analysis);

            } catch (Exception e) {
                e.printStackTrace();
            }

        }, ContextCompat.getMainExecutor(this));
    }
}
