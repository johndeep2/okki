package com.gpstracker;

import android.app.*;
import android.content.*;
import android.location.*;
import android.os.*;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import java.util.ArrayList;

public class GpsTrackingService extends Service implements LocationListener {

    public static final String TAG = "GpsTrackingService";
    public static final String CHANNEL_ID = "gps_tracking_channel";
    public static final String ACTION_START = "ACTION_START";
    public static final String ACTION_STOP = "ACTION_STOP";

    // Broadcast để gửi dữ liệu về MainActivity
    public static final String BROADCAST_LOCATION = "com.gpstracker.LOCATION_UPDATE";
    public static final String BROADCAST_SEGMENT_DONE = "com.gpstracker.SEGMENT_DONE";

    // Cài đặt GPS
    private static final float MIN_DISTANCE_METERS = 15f;   // chỉ ghi khi đi >= 15m
    private static final long MIN_TIME_MS = 2000;           // cập nhật mỗi 2 giây
    private static final int MAX_POINTS_PER_SEGMENT = 20;
    private static final float MIN_ACCURACY_METERS = 25f;   // bỏ qua nếu GPS sai > 25m

    private LocationManager locationManager;
    private ArrayList<TrackPoint> currentSegment = new ArrayList<>();
    private ArrayList<ArrayList<TrackPoint>> allSegments = new ArrayList<>();
    private Location lastLocation = null;
    private float totalDistance = 0f;
    private int totalPoints = 0;
    private boolean isTracking = false;

    @Override
    public void onCreate() {
        super.onCreate();
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_STICKY;

        String action = intent.getAction();
        if (ACTION_START.equals(action)) {
            startTracking();
        } else if (ACTION_STOP.equals(action)) {
            stopTracking();
        }
        return START_STICKY; // Tự khởi động lại nếu bị kill
    }

    private void startTracking() {
        if (isTracking) return;
        isTracking = true;

        // Khởi động foreground service với notification
        Notification notification = buildNotification("Đang ghi GPS...", "0 điểm | 0 segment");
        startForeground(1, notification);

        try {
            // Dùng GPS_PROVIDER cho chính xác nhất
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                MIN_TIME_MS,
                MIN_DISTANCE_METERS, // Android tự lọc sơ bộ
                this,
                Looper.getMainLooper()
            );

            // Dùng thêm NETWORK_PROVIDER làm fallback
            locationManager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER,
                MIN_TIME_MS,
                MIN_DISTANCE_METERS,
                this,
                Looper.getMainLooper()
            );

            Log.d(TAG, "GPS tracking started");
        } catch (SecurityException e) {
            Log.e(TAG, "No location permission: " + e.getMessage());
        }
    }

    private void stopTracking() {
        isTracking = false;
        locationManager.removeUpdates(this);

        // Seal segment cuối nếu còn điểm
        if (currentSegment.size() >= 2) {
            sealSegment();
        }

        stopForeground(true);
        stopSelf();
        Log.d(TAG, "GPS tracking stopped");
    }

    @Override
    public void onLocationChanged(Location location) {
        // Lọc nhiễu GPS: bỏ qua nếu accuracy kém
        if (location.getAccuracy() > MIN_ACCURACY_METERS) {
            Log.d(TAG, "Skipped: accuracy too low = " + location.getAccuracy() + "m");
            return;
        }

        // Lọc nhiễu: bỏ qua nếu tốc độ vô lý (> 200 km/h)
        if (location.hasSpeed() && location.getSpeed() > 55.5f) {
            Log.d(TAG, "Skipped: speed too high = " + location.getSpeed() + "m/s");
            return;
        }

        // Kiểm tra khoảng cách thực tế
        if (lastLocation != null) {
            float distance = lastLocation.distanceTo(location);
            if (distance < MIN_DISTANCE_METERS) {
                Log.d(TAG, "Skipped: distance too short = " + distance + "m");
                return;
            }
            totalDistance += distance;
        }

        // Ghi điểm
        TrackPoint point = new TrackPoint(
            location.getLatitude(),
            location.getLongitude(),
            location.getAccuracy(),
            location.getSpeed() * 3.6f, // m/s -> km/h
            System.currentTimeMillis()
        );

        currentSegment.add(point);
        lastLocation = location;
        totalPoints++;

        Log.d(TAG, "Point recorded: " + point.lat + ", " + point.lng + " | acc=" + location.getAccuracy());

        // Broadcast về MainActivity
        Intent broadcast = new Intent(BROADCAST_LOCATION);
        broadcast.putExtra("lat", point.lat);
        broadcast.putExtra("lng", point.lng);
        broadcast.putExtra("accuracy", point.accuracy);
        broadcast.putExtra("speed", point.speed);
        broadcast.putExtra("totalPoints", totalPoints);
        broadcast.putExtra("totalDistance", totalDistance);
        broadcast.putExtra("segmentCount", allSegments.size() + 1);
        broadcast.putExtra("currentSegPts", currentSegment.size());
        sendBroadcast(broadcast);

        // Update notification
        updateNotification(totalPoints, allSegments.size() + 1);

        // Đủ 20 điểm → seal segment
        if (currentSegment.size() >= MAX_POINTS_PER_SEGMENT) {
            sealSegment();
        }
    }

    private void sealSegment() {
        ArrayList<TrackPoint> sealed = new ArrayList<>(currentSegment);
        allSegments.add(sealed);
        currentSegment.clear();
        lastLocation = null; // reset để segment mới độc lập

        // Build Google Maps URL
        StringBuilder sb = new StringBuilder("https://www.google.com/maps/dir/");
        for (TrackPoint p : sealed) {
            sb.append(String.format("%.6f,%.6f/", p.lat, p.lng));
        }
        String url = sb.toString();

        Log.d(TAG, "Segment sealed: " + sealed.size() + " points | URL=" + url);

        // Broadcast segment hoàn thành
        Intent broadcast = new Intent(BROADCAST_SEGMENT_DONE);
        broadcast.putExtra("segmentIndex", allSegments.size() - 1);
        broadcast.putExtra("pointCount", sealed.size());
        broadcast.putExtra("url", url);
        sendBroadcast(broadcast);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "GPS Tracking",
                NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Theo dõi GPS chạy nền");
            channel.setSound(null, null);
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String title, String content) {
        Intent stopIntent = new Intent(this, GpsTrackingService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
            this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE);

        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "Dừng", stopPending)
            .setOngoing(true)
            .setSilent(true)
            .build();
    }

    private void updateNotification(int pts, int segs) {
        Notification notification = buildNotification(
            "GPS đang ghi... (" + pts + " điểm)",
            segs + " segment | " + String.format("%.0fm", totalDistance)
        );
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.notify(1, notification);
    }

    @Override public void onProviderEnabled(String provider) {}
    @Override public void onProviderDisabled(String provider) {
        Log.w(TAG, "Provider disabled: " + provider);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        super.onDestroy();
        locationManager.removeUpdates(this);
    }

    // Model
    public static class TrackPoint {
        public double lat, lng;
        public float accuracy, speed;
        public long timestamp;

        public TrackPoint(double lat, double lng, float accuracy, float speed, long timestamp) {
            this.lat = lat; this.lng = lng;
            this.accuracy = accuracy; this.speed = speed;
            this.timestamp = timestamp;
        }
    }
}
