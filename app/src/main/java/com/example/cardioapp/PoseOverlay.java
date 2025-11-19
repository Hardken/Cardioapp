package com.example.cardioapp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.google.mlkit.vision.pose.Pose;
import com.google.mlkit.vision.pose.PoseLandmark;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class PoseOverlay extends View {

    private Pose pose;
    private boolean isFrontCamera = false;

    private Paint pointPaint;
    private Paint linePaint;
    private Paint textPaint;

    public PoseOverlay(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        pointPaint = new Paint();
        pointPaint.setColor(Color.GREEN);
        pointPaint.setStyle(Paint.Style.FILL);
        pointPaint.setStrokeWidth(10f);
        pointPaint.setAntiAlias(true);

        linePaint = new Paint();
        linePaint.setColor(Color.argb(180, 0, 255, 128));
        linePaint.setStrokeWidth(6f);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setAntiAlias(true);

        textPaint = new Paint();
        textPaint.setColor(Color.YELLOW);
        textPaint.setTextSize(48f);
        textPaint.setAntiAlias(true);
    }

    public void setFrontCamera(boolean value) {
        this.isFrontCamera = value;
    }

    public void setPose(Pose pose) {
        this.pose = pose;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        if (isFrontCamera) {
            // mirror overlay so landmarks match mirrored PreviewView
            canvas.scale(-1f, 1f, getWidth() / 2f, getHeight() / 2f);
        }

        if (pose == null) return;

        // draw skeleton lines
        drawSkeleton(canvas);

        // draw landmarks as points
        for (PoseLandmark landmark : pose.getAllPoseLandmarks()) {
            float x = landmark.getPosition().x;
            float y = landmark.getPosition().y;
            canvas.drawCircle(x, y, 8f, pointPaint);
        }

        // Detect posture and draw text
        String posture = detectPosture();
        if (posture != null) {
            canvas.drawText("Postura: " + posture.toUpperCase(Locale.ROOT), 20f, 60f, textPaint);
            if (!posture.equals("parado")) {
                canvas.drawText("AVISO: Mala postura para ECG", 20f, 120f, textPaint);
            }
        }
    }

    private void drawSkeleton(Canvas canvas) {
        // list of pairs to connect (use landmark constants)
        int[][] pairs = {
                {PoseLandmark.LEFT_SHOULDER, PoseLandmark.RIGHT_SHOULDER},
                {PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW},
                {PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST},
                {PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW},
                {PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST},
                {PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_HIP},
                {PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_HIP},
                {PoseLandmark.LEFT_HIP, PoseLandmark.RIGHT_HIP},
                {PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE},
                {PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE},
                {PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE},
                {PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE}
        };

        List<PoseLandmark> lm = pose.getAllPoseLandmarks();
        for (int[] p : pairs) {
            PoseLandmark a = pose.getPoseLandmark(p[0]);
            PoseLandmark b = pose.getPoseLandmark(p[1]);
            if (a != null && b != null) {
                canvas.drawLine(a.getPosition().x, a.getPosition().y,
                        b.getPosition().x, b.getPosition().y, linePaint);
            }
        }
    }

    /**
     * Detect posture using shoulders and hips.
     * Returns: "parado", "sentado", "acostado" or null if not enough landmarks
     */
    public String detectPosture() {
        PoseLandmark ls = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER);
        PoseLandmark rs = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER);
        PoseLandmark lh = pose.getPoseLandmark(PoseLandmark.LEFT_HIP);
        PoseLandmark rh = pose.getPoseLandmark(PoseLandmark.RIGHT_HIP);

        if (ls == null || rs == null || lh == null || rh == null) return null;

        float midShoulderX = (ls.getPosition().x + rs.getPosition().x) / 2f;
        float midShoulderY = (ls.getPosition().y + rs.getPosition().y) / 2f;
        float midHipX = (lh.getPosition().x + rh.getPosition().x) / 2f;
        float midHipY = (lh.getPosition().y + rh.getPosition().y) / 2f;

        // vector torso (shoulder -> hip)
        float vx = midShoulderX - midHipX;
        float vy = midShoulderY - midHipY;

        // angle relative to vertical: use atan2(vx, vy) so zero when vx=0 (vertical)
        double angleRad = Math.atan2(vx, vy);
        double angleDeg = Math.abs(Math.toDegrees(angleRad));

        // Also check vertical distance proportion to height to detect lying
        float torsoLen = (float)Math.hypot(vx, vy);
        float shoulderToAnkle = estimateBodyHeight();

        // thresholds (tune if needed)
        if (angleDeg <= 20) {
            return "parado";
        } else if (angleDeg <= 50) {
            return "sentado";
        } else {
            return "acostado";
        }
    }

    /**
     * Estimate approximate person height in pixels using shoulders->ankles if available.
     */
    private float estimateBodyHeight() {
        PoseLandmark leftAnkle = pose.getPoseLandmark(PoseLandmark.LEFT_ANKLE);
        PoseLandmark rightAnkle = pose.getPoseLandmark(PoseLandmark.RIGHT_ANKLE);
        PoseLandmark ls = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER);
        PoseLandmark rs = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER);

        if (leftAnkle == null || rightAnkle == null || ls == null || rs == null) return 1f;

        float midShoulderX = (ls.getPosition().x + rs.getPosition().x) / 2f;
        float midShoulderY = (ls.getPosition().y + rs.getPosition().y) / 2f;
        float midAnkleX = (leftAnkle.getPosition().x + rightAnkle.getPosition().x) / 2f;
        float midAnkleY = (leftAnkle.getPosition().y + rightAnkle.getPosition().y) / 2f;

        return (float) Math.hypot(midAnkleX - midShoulderX, midAnkleY - midShoulderY);
    }
}
