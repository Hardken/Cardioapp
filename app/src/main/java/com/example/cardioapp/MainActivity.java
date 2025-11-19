package com.example.cardioapp;

import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.Image;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.components.Description;
import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineData;
import com.github.mikephil.charting.data.LineDataSet;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.pose.PoseDetection;
import com.google.mlkit.vision.pose.PoseDetector;
import com.google.mlkit.vision.pose.accurate.AccuratePoseDetectorOptions;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import java.util.UUID;

public class MainActivity extends AppCompatActivity {

    TextView tvStatus, tvECG, tvBPM;
    Button btnConnect;
    LineChart chart;

    BluetoothAdapter btAdapter;
    BluetoothSocket btSocket;
    InputStream btInput;

    LineData lineData;
    LineDataSet dataSet;
    LineDataSet badPostureDataSet;

    int xIndex = 0;
    boolean reading = false;
    StringBuilder buffer = new StringBuilder();

    private volatile boolean badPosture = false;
    private volatile String currentPosture = "desconocida";


    final UUID MY_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvECG = findViewById(R.id.tvECG);
        tvBPM = findViewById(R.id.tvBPM);
        btnConnect = findViewById(R.id.btnConnect);
        chart = findViewById(R.id.ecgChart);
        PreviewView preview = findViewById(R.id.cameraPreview);
        PoseOverlay overlay = findViewById(R.id.poseOverlay);
        startPoseDetection(preview, overlay);

        // 🔹 Inicializar Bluetooth
        btAdapter = BluetoothAdapter.getDefaultAdapter();
        checkPermissions();

        // 🔹 Configurar gráﬁca
        setupChart();

        btnConnect.setOnClickListener(v -> connectToESP32());

    }

    private void setupChart() {
        dataSet = new LineDataSet(null, "ECG Normal");
        dataSet.setLineWidth(1.8f);
        dataSet.setDrawCircles(false);
        dataSet.setDrawValues(false);
        dataSet.setColor(getColor(android.R.color.holo_green_light));
        dataSet.setMode(LineDataSet.Mode.LINEAR);

// --- Dataset rojo para mala postura ---
        badPostureDataSet = new LineDataSet(null, "ECG con mala postura");
        badPostureDataSet.setLineWidth(2f);
        badPostureDataSet.setDrawCircles(false);
        badPostureDataSet.setDrawValues(false);
        badPostureDataSet.setColor(Color.RED);
        badPostureDataSet.setMode(LineDataSet.Mode.LINEAR);

// Ahora agregar ambos datasets a la gráfica
        lineData = new LineData();
        lineData.addDataSet(dataSet);
        lineData.addDataSet(badPostureDataSet);

        chart.setData(lineData);

    }

    private void addBadPostureEntry(float val) {
        if (lineData == null || badPostureDataSet == null) return;
        if (Float.isNaN(val)) return;

        badPostureDataSet.addEntry(new Entry(xIndex++, val));

        // Mantener solo últimos MAX_POINTS
        if (badPostureDataSet.getEntryCount() > MAX_POINTS) {
            badPostureDataSet.removeFirst();
            for (int i = 0; i < badPostureDataSet.getEntryCount(); i++) {
                badPostureDataSet.getEntryForIndex(i).setX(i);
            }
            xIndex = badPostureDataSet.getEntryCount();
        }

        lineData.notifyDataChanged();
        chart.notifyDataSetChanged();
        chart.setVisibleXRangeMaximum(MAX_POINTS);
        chart.moveViewToX(badPostureDataSet.getEntryCount());
        chart.invalidate();
    }

    private void checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requestPermissions(new String[] {
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN
            }, 1);
        }
    }

    private void connectToESP32() {
        if (!btAdapter.isEnabled()) {
            Toast.makeText(this, "Activa Bluetooth", Toast.LENGTH_SHORT).show();
            return;
        }

        tvStatus.setText("Buscando dispositivo...");

        BluetoothDevice device = null;
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            // TODO: Consider calling
            //    ActivityCompat#requestPermissions
            // here to request the missing permissions, and then overriding
            //   public void onRequestPermissionsResult(int requestCode, String[] permissions,
            //                                          int[] grantResults)
            // to handle the case where the user grants the permission. See the documentation
            // for ActivityCompat#requestPermissions for more details.
            return;
        }
        Set<BluetoothDevice> paired = btAdapter.getBondedDevices();

        for (BluetoothDevice d : paired) {
            if (d.getName().equals("ESP32-BT")) {
                device = d;
                break;
            }
        }

        if (device == null) {
            tvStatus.setText("ESP32-BT no emparejado");
            return;
        }

        try {
            btSocket = device.createRfcommSocketToServiceRecord(MY_UUID);
            btSocket.connect();

            btInput = btSocket.getInputStream();
            //tvStatus.setText("Conectado");
            reading = true;

            new Thread(this::readData).start();

        } catch (Exception e) {
            tvStatus.setText("Error");
            e.printStackTrace();
        }
    }

    private void readData() {
        byte[] bufferRead = new byte[256];
        int bytes;

        try {
            while (reading) {
                if ((bytes = btInput.read(bufferRead)) > 0) {
                    String data = new String(bufferRead, 0, bytes);
                    buffer.append(data);

                    int endIndex;
                    while ((endIndex = buffer.indexOf("\n")) >= 0) {
                        String line = buffer.substring(0, endIndex).trim();
                        buffer.delete(0, endIndex + 1);

                        runOnUiThread(() -> processLine(line));
                    }
                }
            }

        } catch (IOException ignored) { }
    }

    private void processLine(String line) {
        if (!line.contains("ECG:")) return;

        try {
            line = line.trim().replaceAll("\\s+", " ");

            float ecgValue = 0;
            float bpmValue = 0;

            if (line.contains("ECG:")) {
                int start = line.indexOf("ECG:") + 4;
                int end = line.indexOf("BPM:");
                if (end > start) {
                    ecgValue = Float.parseFloat(line.substring(start, end).trim());
                }
            }

            if (line.contains("BPM:")) {
                int start = line.indexOf("BPM:") + 4;
                bpmValue = Float.parseFloat(line.substring(start).trim());
            }

            // Mostrar valores en pantalla
            tvECG.setText(String.format("ECG: %.2f", ecgValue));
            tvBPM.setText(String.format("BPM: %.2f", bpmValue));

            // --- INTEGRACIÓN CON POSTURA ---
            if (badPosture) {
                // ⚠ Advertir
                tvStatus.setText("MALA POSTURA: " + currentPosture.toUpperCase());
                tvStatus.setTextColor(Color.RED);

                // OPCIÓN 1: No graficar datos
                addBadPostureEntry(ecgValue);
                return;

                // OPCIÓN 2 (si la quieres): graficar, pero marcando en rojo

            }

            // --- Si postura es correcta, graficamos normal ---
            if (!Float.isNaN(ecgValue)) {
                addEntry(ecgValue);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }



    private static final int MAX_POINTS = 300; // cantidad visible en la gráfica

    private void addEntry(float val) {
        if (lineData == null || dataSet == null) return;
        if (Float.isNaN(val)) return;

        // Agregar nuevo valor
        dataSet.addEntry(new Entry(xIndex++, val));

        // Mantener solo los últimos MAX_POINTS valores
        if (dataSet.getEntryCount() > MAX_POINTS) {
            dataSet.removeFirst();
            for (int i = 0; i < dataSet.getEntryCount(); i++) {
                dataSet.getEntryForIndex(i).setX(i);
            }
            xIndex = dataSet.getEntryCount();
        }

        lineData.notifyDataChanged();
        chart.notifyDataSetChanged();
        chart.setVisibleXRangeMaximum(MAX_POINTS);
        chart.moveViewToX(dataSet.getEntryCount());
        chart.invalidate();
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

                // --- PREVIEW ---
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                // --- CÁMARA FRONTAL ---
                CameraSelector cameraSelector = new CameraSelector.Builder()
                        .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                        .build();

                // AVISAR QUE LA CÁMARA ES FRONTAL
                overlay.setFrontCamera(true);

                // --- ANALYSIS ---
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
                                            // actualizar overlay y procesar postura
                                            overlay.setPose(pose);

                                            String posture = overlay.detectPosture();
                                            if (posture != null) {
                                                // Mostrar en UI
                                                runOnUiThread(() -> {
                                                    // tvStatus es tu TextView del estado
                                                    if (!posture.equals("parado")) {
                                                        tvStatus.setText("MALA POSTURA: " + posture.toUpperCase());
                                                        tvStatus.setTextColor(Color.RED);
                                                        // Aquí puedes disparar la alerta para el ECG
                                                        // ej: marcar evento en la gráfica o enviar señal al ESP32 si quieres
                                                    } else {
                                                        tvStatus.setText("Postura OK: " + posture);
                                                        tvStatus.setTextColor(Color.GREEN);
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

                // ---- INICIAR CÁMARA ----
                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, analysis);

            } catch (Exception e) {
                e.printStackTrace();
            }

        }, ContextCompat.getMainExecutor(this));
    }


    @Override
    protected void onDestroy() {
        super.onDestroy();
        reading = false;

        try {
            if (btInput != null) btInput.close();
            if (btSocket != null) btSocket.close();
        } catch (Exception ignored) {}
    }
}
