package com.gpstracker;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.view.View;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.*;
import java.util.ArrayList;

public class MainActivity extends AppCompatActivity {

    private static final int PERM_REQUEST = 100;

    // UI
    private Button btnStart, btnStop;
    private TextView tvStatus, tvTotalPts, tvSegCount, tvDistance, tvAccuracy, tvSpeed;
    private LinearLayout segmentContainer;
    private ScrollView scrollView;

    // State
    private ArrayList<SegmentItem> segments = new ArrayList<>();
    private boolean isTracking = false;

    // BroadcastReceiver nhận dữ liệu từ Service
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();

            if (GpsTrackingService.BROADCAST_LOCATION.equals(action)) {
                double lat = intent.getDoubleExtra("lat", 0);
                double lng = intent.getDoubleExtra("lng", 0);
                float acc = intent.getFloatExtra("accuracy", 0);
                float speed = intent.getFloatExtra("speed", 0);
                int totalPts = intent.getIntExtra("totalPoints", 0);
                float totalDist = intent.getFloatExtra("totalDistance", 0);
                int segCount = intent.getIntExtra("segmentCount", 1);
                int curSegPts = intent.getIntExtra("currentSegPts", 0);

                // Update UI
                tvTotalPts.setText(totalPts + "");
                tvSegCount.setText(segCount + "");
                tvAccuracy.setText(String.format("%.0fm", acc));
                tvSpeed.setText(String.format("%.1f km/h", speed));
                tvDistance.setText(totalDist >= 1000
                    ? String.format("%.2f km", totalDist / 1000)
                    : String.format("%.0f m", totalDist));
                tvStatus.setText("Đang ghi... Segment " + segCount + " (" + curSegPts + "/20 điểm)");

            } else if (GpsTrackingService.BROADCAST_SEGMENT_DONE.equals(action)) {
                int idx = intent.getIntExtra("segmentIndex", 0);
                int count = intent.getIntExtra("pointCount", 0);
                String url = intent.getStringExtra("url");

                SegmentItem item = new SegmentItem(idx + 1, count, url);
                segments.add(item);
                addSegmentCard(item);

                // Scroll xuống cuối
                scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));

                Toast.makeText(MainActivity.this,
                    "Segment " + (idx+1) + " hoàn thành! (" + count + " điểm)",
                    Toast.LENGTH_SHORT).show();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bindViews();
        setupButtons();
        checkPermissions();
    }

    private void bindViews() {
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        tvStatus = findViewById(R.id.tvStatus);
        tvTotalPts = findViewById(R.id.tvTotalPts);
        tvSegCount = findViewById(R.id.tvSegCount);
        tvDistance = findViewById(R.id.tvDistance);
        tvAccuracy = findViewById(R.id.tvAccuracy);
        tvSpeed = findViewById(R.id.tvSpeed);
        segmentContainer = findViewById(R.id.segmentContainer);
        scrollView = findViewById(R.id.scrollView);
    }

    private void setupButtons() {
        btnStart.setOnClickListener(v -> startTracking());
        btnStop.setOnClickListener(v -> stopTracking());
        btnStop.setEnabled(false);
    }

    private void startTracking() {
        isTracking = true;
        btnStart.setEnabled(false);
        btnStop.setEnabled(true);
        tvStatus.setText("Đang khởi động GPS...");

        Intent intent = new Intent(this, GpsTrackingService.class);
        intent.setAction(GpsTrackingService.ACTION_START);
        ContextCompat.startForegroundService(this, intent);
    }

    private void stopTracking() {
        isTracking = false;
        btnStart.setEnabled(true);
        btnStop.setEnabled(false);
        tvStatus.setText("Đã dừng");

        Intent intent = new Intent(this, GpsTrackingService.class);
        intent.setAction(GpsTrackingService.ACTION_STOP);
        startService(intent);
    }

    private void addSegmentCard(SegmentItem item) {
        // Tạo card động
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(32, 28, 32, 28);
        card.setBackgroundResource(R.drawable.card_bg);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.setMargins(0, 0, 0, 24);
        card.setLayoutParams(cardParams);

        // Header
        TextView header = new TextView(this);
        header.setText("Segment " + item.segmentNumber + "  •  " + item.pointCount + " điểm");
        header.setTextSize(15f);
        header.setTextColor(0xFF2EA043);
        header.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(header);

        // URL preview
        TextView urlView = new TextView(this);
        urlView.setText(item.url);
        urlView.setTextSize(10f);
        urlView.setTextColor(0xFF8B949E);
        urlView.setMaxLines(2);
        urlView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        urlView.setPadding(0, 12, 0, 16);
        card.addView(urlView);

        // Buttons row
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setWeightSum(2);

        Button btnCopy = new Button(this);
        btnCopy.setText("Copy Link");
        btnCopy.setTextSize(12f);
        btnCopy.setTextColor(0xFFE6EDF3);
        btnCopy.setBackgroundResource(R.drawable.btn_secondary);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        p1.setMargins(0, 0, 12, 0);
        btnCopy.setLayoutParams(p1);
        btnCopy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("gmaps", item.url));
            Toast.makeText(this, "Đã copy Segment " + item.segmentNumber, Toast.LENGTH_SHORT).show();
        });

        Button btnOpen = new Button(this);
        btnOpen.setText("Mở Maps");
        btnOpen.setTextSize(12f);
        btnOpen.setTextColor(0xFFFFFFFF);
        btnOpen.setBackgroundResource(R.drawable.btn_primary);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnOpen.setLayoutParams(p2);
        btnOpen.setOnClickListener(v -> {
            Intent mapIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(item.url));
            mapIntent.setPackage("com.google.android.apps.maps");
            if (mapIntent.resolveActivity(getPackageManager()) != null) {
                startActivity(mapIntent);
            } else {
                // Mở browser nếu không có Google Maps
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(item.url)));
            }
        });

        btnRow.addView(btnCopy);
        btnRow.addView(btnOpen);
        card.addView(btnRow);

        segmentContainer.addView(card);
    }

    // ---- Permissions ----
    private void checkPermissions() {
        ArrayList<String> needed = new ArrayList<>();
        String[] perms = {
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        };
        for (String p : perms) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                needed.add(p);
            }
        }
        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), PERM_REQUEST);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == PERM_REQUEST) {
            for (int r : results) {
                if (r != PackageManager.PERMISSION_GRANTED) {
                    new AlertDialog.Builder(this)
                        .setTitle("Cần quyền GPS")
                        .setMessage("App cần quyền Location để ghi đường đi.\nVào Settings → App → GPS Tracker → Permissions → Location → Always allow.")
                        .setPositiveButton("Mở Settings", (d, w) -> {
                            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                            i.setData(Uri.parse("package:" + getPackageName()));
                            startActivity(i);
                        })
                        .setNegativeButton("Bỏ qua", null)
                        .show();
                    break;
                }
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter();
        filter.addAction(GpsTrackingService.BROADCAST_LOCATION);
        filter.addAction(GpsTrackingService.BROADCAST_SEGMENT_DONE);
        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(receiver); } catch (Exception ignored) {}
    }

    // Model
    static class SegmentItem {
        int segmentNumber, pointCount;
        String url;
        SegmentItem(int n, int c, String u) { segmentNumber=n; pointCount=c; url=u; }
    }
}
